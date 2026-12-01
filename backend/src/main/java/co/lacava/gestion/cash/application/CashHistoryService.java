package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.cash.domain.CashMovement;
import co.lacava.gestion.cash.domain.CashMovementType;
import co.lacava.gestion.cash.domain.CashSession;
import co.lacava.gestion.cash.domain.CashSessionStatus;
import co.lacava.gestion.cash.infrastructure.CashMovementRepository;
import co.lacava.gestion.cash.infrastructure.CashSessionRepository;
import co.lacava.gestion.cash.infrastructure.CashSessionRepository.MethodTotalsRow;
import co.lacava.gestion.cash.infrastructure.CashSessionRepository.SessionMethodTotalsRow;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.InvalidFieldsException;

/**
 * Historial de caja (S16, solo lectura): turnos y movimientos de todos los turnos. Lee las mismas tablas que el turno
 * vigente; no guarda nada propio. Las fechas son días de la hora de Bogotá (inclusivos).
 */
@Service
public class CashHistoryService {

    public static final String RANGE_INVALID = "La fecha inicial no puede ser posterior a la final.";

    /** Orden de los medios en los totales del turno: efectivo primero, luego como la conciliación. */
    private static final List<String> METHOD_ORDER = List.of("CASH", "TRANSFER", "CARD", "NEQUI", "DAVIPLATA");

    private final CashSessionRepository sessions;
    private final CashMovementRepository movements;
    private final CashService cash;
    private final ZoneId businessZone;

    public CashHistoryService(CashSessionRepository sessions, CashMovementRepository movements, CashService cash,
            ZoneId businessZone) {
        this.sessions = sessions;
        this.movements = movements;
        this.cash = cash;
        this.businessZone = businessZone;
    }

    /** Turnos por fecha de apertura, el más reciente primero, con filtros opcionales de estado y fechas. */
    @Transactional(readOnly = true)
    public Page<CashSessionSummary> sessions(CashSessionStatus status, LocalDate from, LocalDate to, int page,
            int size) {
        checkRange(from, to);
        Specification<CashSession> spec = (root, query, cb) -> cb.conjunction();
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (from != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("openedAt"),
                    from.atStartOfDay(businessZone).toInstant()));
        }
        if (to != null) {
            spec = spec.and((root, query, cb) -> cb.lessThan(root.get("openedAt"),
                    to.plusDays(1).atStartOfDay(businessZone).toInstant()));
        }
        Page<CashSession> result = sessions.findAll(spec,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("openedAt"), Sort.Order.desc("id"))));
        Map<Long, List<CashSessionSummary.MethodTotal>> totals = totalsBySession(
                result.getContent().stream().map(CashSession::getId).collect(Collectors.toSet()));
        return result.map(s -> cash.summary(s, totals.getOrDefault(s.getId(), List.of())));
    }

    /** Detalle de un turno: el mismo resumen del turno vigente (movimientos, conteo, conciliación) y lo facturado. */
    @Transactional(readOnly = true)
    public CashSessionDetail detail(long id) {
        CashSession session = sessions.findById(id)
                .orElseThrow(() -> BusinessException.notFound(CashService.SESSION_NOT_FOUND));
        return new CashSessionDetail(cash.view(session), totalsBySession(Set.of(id)).getOrDefault(id, List.of()));
    }

    /** Movimientos de todos los turnos, el más reciente primero. */
    @Transactional(readOnly = true)
    public Page<CashHistoryMovementView> movements(LocalDate from, LocalDate to, Long sessionId,
            CashMovementType type, int page, int size) {
        checkRange(from, to);
        Specification<CashMovement> spec = (root, query, cb) -> cb.conjunction();
        if (sessionId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("session").get("id"), sessionId));
        }
        if (type != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("type"), type));
        }
        if (from != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"),
                    from.atStartOfDay(businessZone).toInstant()));
        }
        if (to != null) {
            spec = spec.and((root, query, cb) -> cb.lessThan(root.get("createdAt"),
                    to.plusDays(1).atStartOfDay(businessZone).toInstant()));
        }
        return movements.findAll(spec,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))))
                .map(CashHistoryMovementView::from);
    }

    private Map<Long, List<CashSessionSummary.MethodTotal>> totalsBySession(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<CashSessionSummary.MethodTotal>> bySession = new LinkedHashMap<>();
        for (SessionMethodTotalsRow row : sessions.totalsBySessions(ids)) {
            bySession.computeIfAbsent(row.getSessionId(), k -> new ArrayList<>()).add(
                    CashSessionSummary.MethodTotal.of(row.getPaymentMethod(), row.getLegacyTransfer(),
                            totalOf(row), row.getBillsCount()));
        }
        bySession.values().forEach(list -> list.sort(Comparator
                .comparingInt((CashSessionSummary.MethodTotal t) -> METHOD_ORDER.indexOf(t.paymentMethod()))
                .thenComparing(CashSessionSummary.MethodTotal::legacy)));
        return bySession;
    }

    private static BigDecimal totalOf(MethodTotalsRow row) {
        return row.getTotal() == null ? BigDecimal.ZERO : row.getTotal();
    }

    private static void checkRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidFieldsException(List.of(new FieldError("from", RANGE_INVALID)));
        }
    }
}
