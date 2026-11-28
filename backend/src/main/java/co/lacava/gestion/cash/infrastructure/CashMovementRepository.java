package co.lacava.gestion.cash.infrastructure;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.cash.domain.CashMovement;
import co.lacava.gestion.cash.domain.CashMovementType;

public interface CashMovementRepository extends JpaRepository<CashMovement, Long> {

    @EntityGraph(attributePaths = "user")
    List<CashMovement> findBySessionIdOrderByCreatedAtAscIdAsc(Long sessionId);

    /** {@code null} cuando el turno no tiene movimientos de ese tipo. */
    @Query("select sum(m.amount) from CashMovement m where m.session.id = :sessionId and m.type = :type")
    BigDecimal sumBySessionAndType(@Param("sessionId") long sessionId, @Param("type") CashMovementType type);
}
