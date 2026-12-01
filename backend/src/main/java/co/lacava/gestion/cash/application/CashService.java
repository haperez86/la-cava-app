package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.shared.AccountLabels;
import co.lacava.gestion.cash.domain.CashCount;
import co.lacava.gestion.cash.domain.CashCountSnapshot;
import co.lacava.gestion.cash.domain.CashMovement;
import co.lacava.gestion.cash.domain.CashMovementType;
import co.lacava.gestion.cash.domain.CashReconciliation;
import co.lacava.gestion.cash.domain.CashResult;
import co.lacava.gestion.cash.domain.CashSession;
import co.lacava.gestion.cash.domain.CashSessionStatus;
import co.lacava.gestion.cash.domain.ReconciledMethod;
import co.lacava.gestion.cash.domain.ReconciliationBucket;
import co.lacava.gestion.cash.infrastructure.CashCountRepository;
import co.lacava.gestion.cash.infrastructure.CashCountSnapshotRepository;
import co.lacava.gestion.cash.infrastructure.CashMovementRepository;
import co.lacava.gestion.cash.infrastructure.CashReconciliationRepository;
import co.lacava.gestion.cash.infrastructure.CashSessionRepository;
import co.lacava.gestion.cash.infrastructure.CashSessionRepository.MethodTotalsRow;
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
    public static final String NEGATIVE_REPORTED = "El total reportado no puede ser negativo.";
    public static final String REPORTED_TOO_LARGE = "El total reportado supera el máximo permitido.";
    public static final String RECONCILIATION_REQUIRED = "Registra el total reportado de %s antes de cerrar el turno.";
    public static final String SESSION_NOT_FOUND = "El turno no existe.";
    public static final String LEGACY_ONLY_TRANSFER = "Solo las transferencias tienen facturas históricas sin especificar.";
    public static final String OBSERVATIONS_TOO_LONG = "Las observaciones admiten máximo 500 caracteres.";
    public static final String COUNT_STALE_MESSAGE = "Hubo movimientos después del conteo. Vuelve a guardar el "
            + "conteo para reconfirmar el arqueo antes de cerrar el turno.";
    public static final String COUNT_STALE_CODE = "COUNT_STALE";
    public static final String OPEN_ACCOUNTS_CODE = "OPEN_ACCOUNTS_CONFIRMATION_REQUIRED";
    public static final int OBSERVATIONS_MAX = 500;

    /** Denominaciones del arqueo en pesos (las mismas de Proto). */
    public static final List<Integer> DENOMINATIONS = List.of(
            100_000, 50_000, 20_000, 10_000, 5_000, 2_000, 1_000, 500, 200, 100, 50);

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal MAX_CASH = new BigDecimal("999999999999");
    /** Medio sin facturas en el turno. */
    private static final MethodTotalsRow NO_BILLS = new MethodTotalsRow() {
        @Override
        public String getPaymentMethod() {
            return null;
        }

        @Override
        public boolean getLegacyTransfer() {
            return false;
        }

        @Override
        public BigDecimal getTotal() {
            return ZERO;
        }

        @Override
        public long getBillsCount() {
            return 0;
        }
    };

    private final CashSessionRepository sessions;
    private final CashMovementRepository movements;
    private final CashCountRepository counts;
    private final CashReconciliationRepository reconciliations;
    private final AppUserRepository users;
    private final Clock clock;
    private final CashCountSnapshotRepository snapshots;
    private final OpenAccountsQuery openAccounts;
    private final JdbcTemplate jdbc;

    public CashService(CashSessionRepository sessions, CashMovementRepository movements, CashCountRepository counts,
            CashReconciliationRepository reconciliations, AppUserRepository users, Clock clock,
            CashCountSnapshotRepository snapshots, OpenAccountsQuery openAccounts, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.movements = movements;
        this.counts = counts;
        this.reconciliations = reconciliations;
        this.users = users;
        this.clock = clock;
        this.snapshots = snapshots;
        this.openAccounts = openAccounts;
    }

    /** Abre el turno con una base &gt; 0 (D54). 409 si ya hay uno abierto. */
    @Transactional
    public CashSessionView open(BigDecimal rawOpeningAmount, long userId) {
        lockOrdersExclusive();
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

    /**
     * Guarda (o reemplaza) el conteo por denominación del turno abierto junto con lo reportado por cada balde
     * conciliable: datáfono, Nequi, Daviplata, transferencias y transferencias históricas (D55, S1, S14; un balde sin
     * valor o {@code null} = pendiente, borra lo guardado) y devuelve contado, esperado y diferencias.
     */
    @Transactional
    public CashSessionView saveCount(List<CashCountInput> inputs, Map<ReconciliationBucket, BigDecimal> rawReported,
            String rawObservations) {
        CashSession session = openSessionForUpdate();
        String observations = observations(rawObservations);
        Map<ReconciliationBucket, BigDecimal> reported = new HashMap<>();
        rawReported.forEach((bucket, value) -> reported.put(bucket, checkReported(value)));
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
        // Lo esperado vigente al guardar: el cierre lo compara con el estado en vivo (S16). Se lee antes de los
        // deletes, que limpian el contexto de persistencia.
        BigDecimal cashSales = cashBillsTotal(session);
        BigDecimal cashIn = zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.IN));
        BigDecimal cashOut = zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.OUT));
        BigDecimal expected = session.getOpeningAmount().add(cashSales).add(cashIn).subtract(cashOut);
        Long sessionId = session.getId();
        counts.deleteForSession(sessionId);
        snapshots.deleteForSession(sessionId);
        counts.saveAll(DENOMINATIONS.stream()
                .map(d -> new CashCount(sessionId, d, quantities.getOrDefault(d, 0)))
                .toList());
        Map<ReconciliationBucket, MethodTotalsRow> totals = billTotals(sessionId);
        Map<ReconciliationBucket, CashReconciliation> saved = savedReconciliations(sessionId);
        for (ReconciliationBucket bucket : buckets(totals, saved)) {
            saveReconciliation(saved, sessionId, bucket, reported.get(bucket), totals);
        }
        totals.forEach((bucket, row) -> snapshots.save(
                new CashCountSnapshot(sessionId, bucket, row.getTotal(), (int) row.getBillsCount())));
        // El delete limpia el contexto de persistencia: se vuelve a leer el turno (ya bloqueado) para armar la vista.
        CashSession locked = openSessionForUpdate();
        locked.recordCount(observations, clock.instant(), cashSales, cashIn, cashOut, expected);
        return view(locked);
    }

    /** Observaciones del arqueo: recortadas, vacías = {@code null}, máximo 500 caracteres. */
    private static String observations(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.length() > OBSERVATIONS_MAX) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, OBSERVATIONS_TOO_LONG);
        }
        return text.isEmpty() ? null : text;
    }

    /**
     * Cierra el turno con el último conteo guardado; sin conteo responde 409, y también si un medio con facturas en
     * el turno no tiene reportado (CA3 de HU-32). Las diferencias no bloquean: se recalculan y quedan guardadas por
     * turno y medio, y la del efectivo con esperado y contado.
     *
     * <p>S16: primero toma el bloqueo consultivo de pedidos en modo EXCLUSIVO ({@link #lockOrdersExclusive()}) y luego
     * el turno FOR UPDATE. Crear y cancelar pedidos toman ese mismo bloqueo en modo COMPARTIDO ({@link #lockOrdersShared()}),
     * así que el cierre espera a los pedidos en vuelo y los nuevos esperan al cierre, haya o no turno abierto. Con eso las
     * cuentas abiertas son estables hasta el commit: lo comparado con la confirmación y lo grabado en
     * {@code closed_with_open_accounts_*} es exactamente lo que queda abierto al cierre efectivo (sin carrera residual).
     * Lo que se cree después del commit ya no encuentra turno abierto.
     */
    @Transactional
    public CashSessionView close(long userId, OpenAccountsSummary confirmOpenAccounts) {
        lockOrdersExclusive();
        CashSession session = openSessionForUpdate();
        List<CashCount> savedCounts = counts.findForSession(session.getId());
        if (savedCounts.isEmpty()) {
            throw BusinessException.conflict(COUNT_REQUIRED);
        }
        Map<ReconciliationBucket, CashReconciliation> saved = savedReconciliations(session.getId());
        Map<ReconciliationBucket, MethodTotalsRow> totals = billTotals(session.getId());
        // S16: lo esperado debe ser lo mismo que el usuario vio al guardar el conteo; si cambió, reconfirmar.
        Staleness staleness = staleness(session, savedCounts, totals);
        if (staleness.stale()) {
            throw new BusinessException(HttpStatus.CONFLICT, COUNT_STALE_MESSAGE,
                    Map.of("code", COUNT_STALE_CODE, "changes", staleness.changes()));
        }
        // Un balde sin facturas no necesita reporte (cierra con 0); uno con facturas y sin reportado bloquea.
        List<ReconciliationBucket> all = buckets(totals, saved);
        List<String> missing = new ArrayList<>();
        for (ReconciliationBucket bucket : all) {
            if (!saved.containsKey(bucket) && totals.getOrDefault(bucket, NO_BILLS).getBillsCount() > 0) {
                missing.add(bucket.label());
            }
        }
        if (!missing.isEmpty()) {
            throw BusinessException.conflict(RECONCILIATION_REQUIRED.formatted(joinLabels(missing)));
        }
        // S16: con cuentas abiertas solo se cierra si el usuario confirmó exactamente lo que hay ahora; las cuentas y
        // sus pedidos no se tocan.
        OpenAccountsSummary pending = openAccounts.summarize();
        if (pending.count() > 0 && !pending.sameAs(confirmOpenAccounts)) {
            throw new BusinessException(HttpStatus.CONFLICT, openAccountsMessage(pending),
                    Map.of("code", OPEN_ACCOUNTS_CODE, "openAccounts", pending,
                            "changed", confirmOpenAccounts != null));
        }
        for (ReconciliationBucket bucket : all) {
            MethodTotalsRow live = totals.getOrDefault(bucket, NO_BILLS);
            CashReconciliation row = saved.get(bucket);
            if (row == null) {
                reconciliations.save(new CashReconciliation(session.getId(), bucket, live.getTotal(), ZERO,
                        (int) live.getBillsCount()));
            } else {
                row.reconcile(live.getTotal(), row.getReported(), (int) live.getBillsCount());
            }
        }
        session.close(user(userId), clock.instant(), expectedCash(session), counted(savedCounts));
        if (pending.count() > 0) {
            session.recordClosedWithOpenAccounts(pending.count(), pending.total());
        }
        return view(session);
    }

    /** Pesos sin decimales con punto de miles, fijo (no depende del locale ni del JDK): 54000 -> 54.000. */
    static String formatPesos(BigDecimal amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setGroupingSeparator('.');
        return new DecimalFormat("#,##0", symbols).format(amount.setScale(0, RoundingMode.HALF_UP));
    }

    static String openAccountsMessage(OpenAccountsSummary pending) {
        String total = formatPesos(pending.total());
        return pending.count() == 1
                ? "Hay 1 cuenta abierta sin cobrar por $ %s. Confirma el cierre para dejarla abierta.".formatted(total)
                : "Hay %d cuentas abiertas sin cobrar por $ %s. Confirma el cierre para dejarlas abiertas."
                        .formatted(pending.count(), total);
    }

    /** Resultado de comparar lo esperado en vivo con la instantánea guardada junto al conteo (S16). */
    record Staleness(boolean stale, List<CashSessionView.StaleChange> changes) {
        static final Staleness FRESH = new Staleness(false, List.of());
    }

    /**
     * Compara el estado en vivo con la instantánea del conteo: efectivo en facturas, entradas, salidas y, por balde,
     * total y número de facturas. Sin conteo guardado no hay nada que reconfirmar; con conteo y sin instantánea (turno
     * abierto antes de V16) se exige guardarlo de nuevo.
     */
    private Staleness staleness(CashSession session, List<CashCount> savedCounts,
            Map<ReconciliationBucket, MethodTotalsRow> liveTotals) {
        if (session.getStatus() != CashSessionStatus.OPEN || savedCounts.isEmpty()) {
            return Staleness.FRESH;
        }
        if (session.getCountSavedAt() == null) {
            return new Staleness(true, List.of());
        }
        List<CashSessionView.StaleChange> changes = new ArrayList<>();
        addChange(changes, "CASH_SALES", "Ventas en efectivo", session.getCountCashSales(), cashBillsTotal(session));
        addChange(changes, "CASH_IN", "Entradas de efectivo", session.getCountCashIn(),
                zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.IN)));
        addChange(changes, "CASH_OUT", "Salidas de efectivo", session.getCountCashOut(),
                zeroIfNull(movements.sumBySessionAndType(session.getId(), CashMovementType.OUT)));
        Map<ReconciliationBucket, CashCountSnapshot> before = new LinkedHashMap<>();
        snapshots.findForSession(session.getId()).forEach(s -> before.put(s.getBucket(), s));
        Set<ReconciliationBucket> bucketsSeen = new LinkedHashSet<>(ReconciliationBucket.ALWAYS);
        bucketsSeen.add(ReconciliationBucket.LEGACY_TRANSFER);
        bucketsSeen.addAll(before.keySet());
        bucketsSeen.addAll(liveTotals.keySet());
        for (ReconciliationBucket bucket : bucketsSeen) {
            CashCountSnapshot old = before.get(bucket);
            MethodTotalsRow now = liveTotals.get(bucket);
            BigDecimal oldTotal = old == null ? ZERO : old.getTotal();
            BigDecimal nowTotal = now == null ? ZERO : now.getTotal();
            long oldCount = old == null ? 0 : old.getBillsCount();
            long nowCount = now == null ? 0 : now.getBillsCount();
            if (oldTotal.compareTo(nowTotal) != 0 || oldCount != nowCount) {
                changes.add(new CashSessionView.StaleChange(
                        bucket.legacy() ? "TRANSFER_LEGACY" : bucket.method().name(), bucket.label(), oldTotal,
                        nowTotal));
            }
        }
        return new Staleness(!changes.isEmpty(), changes);
    }

    private static void addChange(List<CashSessionView.StaleChange> changes, String key, String label,
            BigDecimal before, BigDecimal now) {
        BigDecimal old = zeroIfNull(before);
        if (old.compareTo(now) != 0) {
            changes.add(new CashSessionView.StaleChange(key, label, old, now));
        }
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

    /**
     * Clave fija del bloqueo consultivo de PostgreSQL que ordena pedidos contra apertura y cierre de caja (S16).
     * Es un bloqueo de transacción ({@code pg_advisory_xact_lock*}): se libera solo al terminar la transacción, así que
     * nunca queda retenido en una conexión del pool.
     */
    public static final long ORDERS_LOCK_KEY = 7_160_001L;

    /**
     * Primer bloqueo de crear y cancelar pedidos: consultivo COMPARTIDO (varios pedidos a la vez no se bloquean), exista o
     * no un turno abierto. Un turno no puede abrirse ni cerrarse mientras haya una creación o cancelación en vuelo, y
     * ninguna nueva empieza durante la apertura o el cierre.
     *
     * <p>Orden único de bloqueos del sistema: consultivo (compartido en crear/cancelar; exclusivo en abrir/cerrar) →
     * turno (exclusivo en apertura, cobro, cierre, movimiento y conteo) → dining_table → pedidos → producto → lotes. Cobro,
     * movimiento y conteo no toman el consultivo. Nadie promueve un bloqueo compartido a exclusivo en su transacción.
     * Debe llamarse dentro de una transacción.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockOrdersShared() {
        jdbc.query("select pg_advisory_xact_lock_shared(?)", rs -> {
        }, ORDERS_LOCK_KEY);
    }

    /** Bloqueo consultivo EXCLUSIVO de abrir y cerrar caja: espera a los pedidos en vuelo (ver {@link #lockOrdersShared()}). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockOrdersExclusive() {
        jdbc.query("select pg_advisory_xact_lock(?)", rs -> {
        }, ORDERS_LOCK_KEY);
    }

    private CashSession openSessionForUpdate() {
        return sessions.findForUpdateByStatus(CashSessionStatus.OPEN)
                .orElseThrow(() -> BusinessException.conflict(NO_OPEN));
    }

    private AppUser user(long userId) {
        return users.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("El usuario de la sesión no existe."));
    }

    CashSessionView view(CashSession session) {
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
                : (savedCounts.isEmpty() || session.getCountSavedAt() == null ? null : counted(savedCounts));
        BigDecimal difference = closed ? session.getDifference()
                : (counted == null ? null : counted.subtract(expected));
        CashResult result = difference == null ? null : CashResult.of(difference);
        Staleness staleness = staleness(session, savedCounts, billTotals(session.getId()));
        OpenAccountsSummary closedWith = session.getClosedWithOpenAccountsCount() == null ? null
                : new OpenAccountsSummary(session.getClosedWithOpenAccountsCount(),
                        zeroIfNull(session.getClosedWithOpenAccountsTotal()));

        return new CashSessionView(session.getId(), session.getStatus(), session.getOpeningAmount(),
                session.getOpenedAt(), session.getOpenedBy().getFullName(), session.getClosedAt(),
                session.getClosedBy() == null ? null : session.getClosedBy().getFullName(),
                cashBillsTotal(session), cashIn, cashOut, expected, counted, difference, result,
                savedCounts.stream().map(CashCountView::from).toList(), movementViews,
                reconciliationViews(session, closed), session.getObservations(), session.getCountSavedAt(),
                staleness.stale(), staleness.changes(), closed ? null : openAccounts.summarize(), closedWith);
    }

    /** Resumen del turno para el historial; {@code totals} son los totales facturados por medio del turno. */
    CashSessionSummary summary(CashSession session, List<CashSessionSummary.MethodTotal> totals) {
        boolean closed = session.getStatus() == CashSessionStatus.CLOSED;
        BigDecimal expected = closed ? session.getExpectedCash() : expectedCash(session);
        BigDecimal counted = session.getCountedCash();
        BigDecimal difference = session.getDifference();
        if (!closed) {
            // Un turno abierto sin conteo guardado (countSavedAt nulo) está PENDIENTE: nunca se calcula contado, diferencia
            // ni resultado a partir de 0 (S16).
            List<CashCount> savedCounts = session.getCountSavedAt() == null ? List.of() : counts.findForSession(session.getId());
            counted = savedCounts.isEmpty() ? null : counted(savedCounts);
            difference = counted == null ? null : counted.subtract(expected);
        }
        OpenAccountsSummary closedWith = session.getClosedWithOpenAccountsCount() == null ? null
                : new OpenAccountsSummary(session.getClosedWithOpenAccountsCount(),
                        zeroIfNull(session.getClosedWithOpenAccountsTotal()));
        return new CashSessionSummary(session.getId(), session.getStatus(), session.getOpenedAt(),
                session.getOpenedBy().getFullName(), session.getClosedAt(),
                session.getClosedBy() == null ? null : session.getClosedBy().getFullName(),
                session.getOpeningAmount(), expected, counted, difference,
                difference == null ? null : CashResult.of(difference), session.getObservations(), closedWith,
                totals);
    }

    /**
     * Conciliación de datáfono y transferencias (D55). Con el turno cerrado se muestran los valores guardados;
     * abierto, el esperado sale de las facturas actuales y el reportado es el último guardado.
     */
    private List<CashSessionView.Reconciliation> reconciliationViews(CashSession session, boolean closed) {
        Map<ReconciliationBucket, MethodTotalsRow> totals = billTotals(session.getId());
        Map<ReconciliationBucket, CashReconciliation> saved = savedReconciliations(session.getId());
        List<CashSessionView.Reconciliation> views = new ArrayList<>();
        for (ReconciliationBucket bucket : buckets(totals, saved)) {
            CashReconciliation row = saved.get(bucket);
            MethodTotalsRow live = totals.getOrDefault(bucket, NO_BILLS);
            BigDecimal expected = closed && row != null ? row.getExpected() : live.getTotal();
            long billsCount = closed && row != null ? row.getBillsCount() : live.getBillsCount();
            // Sin reportado guardado, un medio sin facturas cuenta como 0 reportado; con facturas queda pendiente.
            BigDecimal reported = row != null ? row.getReported() : (live.getBillsCount() == 0 ? ZERO : null);
            BigDecimal difference = reported == null ? null : reported.subtract(expected);
            views.add(new CashSessionView.Reconciliation(bucket.method(), bucket.legacy(), bucket.label(), expected,
                    reported, difference, CashResult.ofReconciliation(reported, expected), billsCount));
        }
        return views;
    }

    /** Facturas del turno de un medio, de la más reciente a la más antigua, paginadas (CA4 de HU-32). */
    @Transactional(readOnly = true)
    public Page<ReconciliationBillView> reconciliationBills(long sessionId, ReconciledMethod method, boolean legacy,
            int page, int size) {
        if (legacy && method != ReconciledMethod.TRANSFER) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, LEGACY_ONLY_TRANSFER);
        }
        if (!sessions.existsById(sessionId)) {
            throw BusinessException.notFound(SESSION_NOT_FOUND);
        }
        return sessions.billsByMethod(sessionId, method.name(), legacy, PageRequest.of(page, size))
                .map(b -> new ReconciliationBillView(b.getNumber(), b.getCreatedAt(), b.getTableNumber(),
                        b.getTotal(), b.getApprovalCode(), b.getTransferReference(),
                        AccountLabels.of("TAB".equals(b.getKind()), b.getTableNumber(), b.getCustomerName(),
                                b.getTicketNumber())));
    }

    private void saveReconciliation(Map<ReconciliationBucket, CashReconciliation> saved, long sessionId,
            ReconciliationBucket bucket, BigDecimal reported, Map<ReconciliationBucket, MethodTotalsRow> totals) {
        MethodTotalsRow live = totals.getOrDefault(bucket, NO_BILLS);
        CashReconciliation row = saved.get(bucket);
        if (reported == null) {
            // Vacío: vuelve a quedar pendiente y el cierre lo seguirá exigiendo si hay facturas.
            if (row != null) {
                reconciliations.delete(row);
                saved.remove(bucket);
            }
            return;
        }
        if (row == null) {
            reconciliations.save(new CashReconciliation(sessionId, bucket, live.getTotal(), reported,
                    (int) live.getBillsCount()));
        } else {
            row.reconcile(live.getTotal(), reported, (int) live.getBillsCount());
        }
    }

    private Map<ReconciliationBucket, CashReconciliation> savedReconciliations(long sessionId) {
        Map<ReconciliationBucket, CashReconciliation> saved = new LinkedHashMap<>();
        reconciliations.findForSession(sessionId).forEach(row -> saved.put(row.getBucket(), row));
        return saved;
    }

    private Map<ReconciliationBucket, MethodTotalsRow> billTotals(long sessionId) {
        Map<ReconciliationBucket, MethodTotalsRow> totals = new LinkedHashMap<>();
        sessions.totalsByReconciledMethod(sessionId).forEach(row -> totals.put(
                new ReconciliationBucket(ReconciledMethod.valueOf(row.getPaymentMethod()), row.getLegacyTransfer()),
                row));
        return totals;
    }

    /**
     * Baldes del turno: los medios conciliables nuevos siempre, y el de transferencias históricas solo si el turno
     * tiene facturas históricas o un reportado guardado (S14).
     */
    private static List<ReconciliationBucket> buckets(Map<ReconciliationBucket, MethodTotalsRow> totals,
            Map<ReconciliationBucket, CashReconciliation> saved) {
        List<ReconciliationBucket> all = new ArrayList<>(ReconciliationBucket.ALWAYS);
        if (totals.containsKey(ReconciliationBucket.LEGACY_TRANSFER)
                || saved.containsKey(ReconciliationBucket.LEGACY_TRANSFER)) {
            all.add(ReconciliationBucket.LEGACY_TRANSFER);
        }
        return all;
    }

    private static String joinLabels(List<String> labels) {
        if (labels.size() == 1) {
            return labels.getFirst();
        }
        return String.join(", ", labels.subList(0, labels.size() - 1)) + " y " + labels.getLast();
    }

    /** Total reportado válido y con 2 decimales, o {@code null} si se dejó vacío (pendiente). */
    private static BigDecimal checkReported(BigDecimal reported) {
        if (reported == null) {
            return null;
        }
        BigDecimal value = reported.setScale(2, RoundingMode.HALF_UP);
        if (value.signum() < 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, NEGATIVE_REPORTED);
        }
        if (value.compareTo(MAX_CASH) > 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, REPORTED_TOO_LARGE);
        }
        return value;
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
