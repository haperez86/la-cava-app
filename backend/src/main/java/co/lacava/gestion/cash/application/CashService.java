package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.cash.domain.CashCount;
import co.lacava.gestion.cash.domain.CashMovement;
import co.lacava.gestion.cash.domain.CashMovementType;
import co.lacava.gestion.cash.domain.CashResult;
import co.lacava.gestion.cash.domain.CashSession;
import co.lacava.gestion.cash.domain.CashSessionStatus;
import co.lacava.gestion.cash.infrastructure.CashCountRepository;
import co.lacava.gestion.cash.infrastructure.CashMovementRepository;
import co.lacava.gestion.cash.infrastructure.CashSessionRepository;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.infrastructure.AppUserRepository;

/** Apertura, movimientos, arqueo y cierre del turno de caja (LCV-HU-16, docs/01 §7, D44). */
@Service
public class CashService {

    public static final String ALREADY_OPEN = "Ya hay un turno de caja abierto. Ciérralo antes de abrir otro.";
    public static final String NO_OPEN = "No hay un turno de caja abierto.";
    public static final String OUT_ABOVE_EXPECTED = "La salida supera el efectivo esperado en caja.";
    public static final String COUNT_REQUIRED = "Realiza el arqueo antes de cerrar el turno.";
    public static final String INVALID_DENOMINATION = "El arqueo incluye una denominación no válida.";
    public static final String DUPLICATE_DENOMINATION = "El arqueo tiene denominaciones repetidas.";
    public static final String NEGATIVE_QUANTITY = "La cantidad contada no puede ser negativa.";

    /** Denominaciones del arqueo en pesos (las mismas de Proto). */
    public static final List<Integer> DENOMINATIONS = List.of(
            100_000, 50_000, 20_000, 10_000, 5_000, 2_000, 1_000, 500, 200, 100, 50);

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal MAX_CASH = new BigDecimal("999999999999");

    private final CashSessionRepository sessions;
    private final CashMovementRepository movements;
    private final CashCountRepository counts;
    private final AppUserRepository users;
    private final Clock clock;

    public CashService(CashSessionRepository sessions, CashMovementRepository movements, CashCountRepository counts,
            AppUserRepository users, Clock clock) {
        this.sessions = sessions;
        this.movements = movements;
        this.counts = counts;
        this.users = users;
        this.clock = clock;
    }

    /** Abre el turno con una base &gt; 0 (D54). 409 si ya hay uno abierto. */
    @Transactional
    public CashSessionView open(BigDecimal rawOpeningAmount, long userId) {
        BigDecimal openingAmount = rawOpeningAmount.setScale(2, RoundingMode.HALF_UP);
        if (openingAmount.signum() <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "La base inicial debe ser mayor que cero.");
        }
        if (sessions.findFirstByStatusOrderByIdDesc(CashSessionStatus.OPEN).isPresent()) {
            throw BusinessException.conflict(ALREADY_OPEN);
        }
        CashSession session = new CashSession(openingAmount, user(userId), clock.instant());
        try {
            // El índice único parcial resuelve la carrera de dos aperturas simultáneas.
            sessions.saveAndFlush(session);
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict(ALREADY_OPEN);
        }
        return view(session);
    }

    /** Turno abierto con su resumen, o vacío si la caja está cerrada. */
    @Transactional(readOnly = true)
    public Optional<CashSessionView> current() {
        return sessions.findFirstByStatusOrderByIdDesc(CashSessionStatus.OPEN).map(this::view);
    }

    /**
     * Registra una entrada o salida con concepto y valor &gt; 0. Una salida no puede superar el efectivo esperado.
     * El turno se bloquea para que dos salidas simultáneas no lean el mismo esperado.
     */
    @Transactional
    public CashMovementView addMovement(CashMovementType type, BigDecimal rawAmount, String rawReason, long userId) {
        BigDecimal amount = rawAmount.setScale(2, RoundingMode.HALF_UP);
        CashSession session = openSessionForUpdate();
        String reason = rawReason == null ? "" : rawReason.trim();
        if (reason.isEmpty() || reason.length() > 120) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "Indica el concepto del movimiento (máximo 120 caracteres).");
        }
        if (amount.signum() <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "El valor debe ser mayor que cero.");
        }
        if (type == CashMovementType.OUT && amount.compareTo(expectedCash(session)) > 0) {
            throw BusinessException.rule(OUT_ABOVE_EXPECTED);
        }
        CashMovement movement = movements.save(
                new CashMovement(session, type, amount, reason, user(userId), clock.instant()));
        return CashMovementView.from(movement);
    }

    /** Guarda (o reemplaza) el conteo por denominación del turno abierto y devuelve contado, esperado y diferencia. */
    @Transactional
    public CashSessionView saveCount(List<CashCountInput> inputs) {
        CashSession session = openSessionForUpdate();
        Map<Integer, Integer> quantities = new HashMap<>();
        for (CashCountInput input : inputs) {
            if (input == null || !DENOMINATIONS.contains(input.denomination())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, INVALID_DENOMINATION);
            }
            if (input.quantity() < 0) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, NEGATIVE_QUANTITY);
            }
            if (quantities.putIfAbsent(input.denomination(), input.quantity()) != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, DUPLICATE_DENOMINATION);
            }
        }
        BigDecimal counted = DENOMINATIONS.stream()
                .map(d -> BigDecimal.valueOf(d).multiply(BigDecimal.valueOf(quantities.getOrDefault(d, 0))))
                .reduce(ZERO, BigDecimal::add);
        if (counted.compareTo(MAX_CASH) > 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "El efectivo contado supera el máximo permitido.");
        }
        counts.deleteForSession(session.getId());
        counts.saveAll(DENOMINATIONS.stream()
                .map(d -> new CashCount(session.getId(), d, quantities.getOrDefault(d, 0)))
                .toList());
        // El delete limpia el contexto de persistencia: se vuelve a leer el turno (ya bloqueado) para armar la vista.
        return view(openSessionForUpdate());
    }

    /**
     * Cierra el turno con el último conteo guardado; sin conteo responde 409. La diferencia no bloquea el cierre:
     * se guarda con esperado y contado.
     */
    @Transactional
    public CashSessionView close(long userId) {
        CashSession session = openSessionForUpdate();
        List<CashCount> savedCounts = counts.findForSession(session.getId());
        if (savedCounts.isEmpty()) {
            throw BusinessException.conflict(COUNT_REQUIRED);
        }
        session.close(user(userId), clock.instant(), expectedCash(session), counted(savedCounts));
        return view(session);
    }

    /**
     * Efectivo esperado del turno (docs/01 §7): base + facturas en efectivo del turno + entradas - salidas.
     * Debe llamarse dentro de la transacción que bloquea el turno.
     */
    BigDecimal expectedCash(CashSession session) {
        return session.getOpeningAmount()
                .add(cashBillsTotal(session))
                .add(zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.IN)))
                .subtract(zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.OUT)));
    }

    /** Suma de las facturas en efectivo del turno (CA2 de HU-16, D44/D46). */
    BigDecimal cashBillsTotal(CashSession session) {
        return zeroIfNull(sessions.sumCashBills(session.getId()));
    }

    /**
     * Bloquea el turno abierto y devuelve su id (cobro de HU-17, D46); sin turno → 409. Serializa los cobros entre
     * sí y con el cierre del turno.
     */
    @Transactional
    public long lockOpenSessionId() {
        return openSessionForUpdate().getId();
    }

    private CashSession openSessionForUpdate() {
        return sessions.findForUpdateByStatus(CashSessionStatus.OPEN)
                .orElseThrow(() -> BusinessException.conflict(NO_OPEN));
    }

    private AppUser user(long userId) {
        return users.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("El usuario de la sesión no existe."));
    }

    private CashSessionView view(CashSession session) {
        List<CashMovementView> movementViews = movements
                .findBySessionIdOrderByCreatedAtAscIdAsc(session.getId()).stream()
                .map(CashMovementView::from)
                .toList();
        BigDecimal cashIn = zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.IN));
        BigDecimal cashOut = zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.OUT));
        boolean closed = session.getStatus() == CashSessionStatus.CLOSED;
        BigDecimal expected = closed ? session.getExpectedCash() : expectedCash(session);

        List<CashCount> savedCounts = counts.findForSession(session.getId());
        BigDecimal counted = closed ? session.getCountedCash()
                : (savedCounts.isEmpty() ? null : counted(savedCounts));
        BigDecimal difference = closed ? session.getDifference()
                : (counted == null ? null : counted.subtract(expected));
        CashResult result = difference == null ? null : CashResult.of(difference);

        return new CashSessionView(session.getId(), session.getStatus(), session.getOpeningAmount(),
                session.getOpenedAt(), session.getOpenedBy().getFullName(), session.getClosedAt(),
                session.getClosedBy() == null ? null : session.getClosedBy().getFullName(),
                cashBillsTotal(session), cashIn, cashOut, expected, counted, difference, result,
                savedCounts.stream().map(CashCountView::from).toList(), movementViews);
    }

    private static BigDecimal counted(List<CashCount> savedCounts) {
        return savedCounts.stream()
                .map(c -> BigDecimal.valueOf(c.getDenomination()).multiply(BigDecimal.valueOf(c.getQuantity())))
                .reduce(ZERO, BigDecimal::add);
    }

    private static BigDecimal zeroIfNull(BigDecimal amount) {
        return amount == null ? ZERO : amount;
    }
}
