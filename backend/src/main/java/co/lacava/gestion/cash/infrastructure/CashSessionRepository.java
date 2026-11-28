package co.lacava.gestion.cash.infrastructure;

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
}
