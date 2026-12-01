package co.lacava.gestion.cash.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.cash.domain.CashSession;
import co.lacava.gestion.cash.domain.CashSessionStatus;

public interface CashSessionRepository
        extends JpaRepository<CashSession, Long>, JpaSpecificationExecutor<CashSession> {

    /** Historial paginado (S16) con quien abrió y cerró cada turno en la misma consulta. */
    @Override
    @EntityGraph(attributePaths = { "openedBy", "closedBy" })
    Page<CashSession> findAll(Specification<CashSession> spec, Pageable pageable);

    /** Facturado por turno y balde (incluye efectivo) para los turnos de una página del historial. */
    @Query(nativeQuery = true, value = """
            SELECT cash_session_id AS sessionId, payment_method AS paymentMethod, legacy_transfer AS legacyTransfer,
                   COALESCE(SUM(total), 0) AS total, COUNT(*) AS billsCount
              FROM bill
             WHERE cash_session_id IN (:ids)
             GROUP BY cash_session_id, payment_method, legacy_transfer
            """)
    List<SessionMethodTotalsRow> totalsBySessions(@Param("ids") Collection<Long> ids);

    interface SessionMethodTotalsRow extends MethodTotalsRow {

        Long getSessionId();
    }

    Optional<CashSession> findFirstByStatusOrderByIdDesc(CashSessionStatus status);

    /**
     * Bloquea el turno abierto mientras se registra un movimiento. Así dos salidas simultáneas no
     * pueden superar el efectivo esperado leyendo el mismo total.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CashSession s where s.status = :status")
    Optional<CashSession> findForUpdateByStatus(@Param("status") CashSessionStatus status);

    /** Suma de las facturas en efectivo del turno (CA2 de HU-16, D46); datáfono y transferencia no cuentan. */
    @Query(nativeQuery = true, value = """
            SELECT COALESCE(SUM(total), 0) FROM bill
             WHERE cash_session_id = :sessionId AND payment_method = 'CASH'
            """)
    BigDecimal sumCashBills(@Param("sessionId") Long sessionId);

    /**
     * Total y cantidad de facturas del turno por balde conciliable (D55, S14): medio + marca de transferencia
     * histórica. El efectivo no se concilia; los baldes sin facturas no aparecen.
     */
    @Query(nativeQuery = true, value = """
            SELECT payment_method AS paymentMethod, legacy_transfer AS legacyTransfer,
                   COALESCE(SUM(total), 0) AS total, COUNT(*) AS billsCount
              FROM bill
             WHERE cash_session_id = :sessionId AND payment_method IN ('TRANSFER', 'CARD', 'NEQUI', 'DAVIPLATA')
             GROUP BY payment_method, legacy_transfer
            """)
    List<MethodTotalsRow> totalsByReconciledMethod(@Param("sessionId") Long sessionId);

    /** Facturas del turno de un medio, la más reciente primero (CA4 de HU-32); consulta nativa: cash no usa billing. */
    @Query(nativeQuery = true, value = """
            SELECT b.number AS number, b.created_at AS createdAt, COALESCE(t.number, 0) AS tableNumber, b.total AS total,
                   b.approval_code AS approvalCode, b.transfer_reference AS transferReference,
                   t.kind AS kind, t.customer_name AS customerName, t.ticket_number AS ticketNumber
              FROM bill b JOIN dining_table t ON t.id = b.table_id
             WHERE b.cash_session_id = :sessionId AND b.payment_method = :method
                   AND b.legacy_transfer = :legacy
             ORDER BY b.created_at DESC, b.id DESC
            """, countQuery = """
            SELECT count(*) FROM bill WHERE cash_session_id = :sessionId AND payment_method = :method
               AND legacy_transfer = :legacy
            """)
    Page<BillRow> billsByMethod(@Param("sessionId") Long sessionId, @Param("method") String method,
            @Param("legacy") boolean legacy, Pageable pageable);

    interface MethodTotalsRow {

        String getPaymentMethod();

        boolean getLegacyTransfer();

        BigDecimal getTotal();

        long getBillsCount();
    }

    interface BillRow {

        String getNumber();

        Instant getCreatedAt();

        int getTableNumber();

        BigDecimal getTotal();

        String getApprovalCode();

        String getTransferReference();

        String getKind();

        String getCustomerName();

        Long getTicketNumber();
    }
}
