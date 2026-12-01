package co.lacava.gestion.cash.infrastructure;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.cash.domain.CashCountSnapshot;
import co.lacava.gestion.cash.domain.CashReconciliationId;

public interface CashCountSnapshotRepository extends JpaRepository<CashCountSnapshot, CashReconciliationId> {

    @Query("select c from CashCountSnapshot c where c.id.sessionId = :sessionId")
    List<CashCountSnapshot> findForSession(@Param("sessionId") long sessionId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CashCountSnapshot c where c.id.sessionId = :sessionId")
    int deleteForSession(@Param("sessionId") long sessionId);
}
