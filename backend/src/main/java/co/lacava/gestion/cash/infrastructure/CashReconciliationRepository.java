package co.lacava.gestion.cash.infrastructure;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.cash.domain.CashReconciliation;
import co.lacava.gestion.cash.domain.CashReconciliationId;

public interface CashReconciliationRepository extends JpaRepository<CashReconciliation, CashReconciliationId> {

    @Query("select r from CashReconciliation r where r.id.sessionId = :sessionId")
    List<CashReconciliation> findForSession(@Param("sessionId") long sessionId);
}
