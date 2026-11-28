package co.lacava.gestion.cash.infrastructure;

import java.math.BigDecimal;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.cash.domain.CashSession;
import co.lacava.gestion.cash.domain.CashSessionStatus;

public interface CashSessionRepository extends JpaRepository<CashSession, Long> {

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
}
