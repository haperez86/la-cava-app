package co.lacava.gestion.cash.infrastructure;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.cash.domain.CashCount;
import co.lacava.gestion.cash.domain.CashCountId;

public interface CashCountRepository extends JpaRepository<CashCount, CashCountId> {

    @Query("select c from CashCount c where c.id.sessionId = :sessionId order by c.id.denomination desc")
    List<CashCount> findForSession(@Param("sessionId") long sessionId);

    /** El arqueo se reemplaza al volver a guardar; se conserva completo, incluidas las cantidades en 0. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CashCount c where c.id.sessionId = :sessionId")
    int deleteForSession(@Param("sessionId") long sessionId);
}
