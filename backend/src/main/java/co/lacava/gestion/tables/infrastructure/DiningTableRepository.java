package co.lacava.gestion.tables.infrastructure;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.tables.domain.DiningTable;
import co.lacava.gestion.tables.domain.TableKind;

public interface DiningTableRepository extends JpaRepository<DiningTable, Long> {

    List<DiningTable> findByKindOrderByNumberAsc(TableKind kind);

    List<DiningTable> findByKindAndActiveTrueOrderByNumberAsc(TableKind kind);

    /** Cuentas de cliente sin cobrar, por ticket. */
    List<DiningTable> findByKindAndClosedAtIsNullOrderByTicketNumberAsc(TableKind kind);

    /**
     * Mesa o cuenta bloqueada hasta el commit (Estabilización Fase 1): serializa crear pedido y cobrar sobre la misma
     * cuenta. Orden de bloqueos: turno de caja → dining_table → pedidos abiertos → producto → lotes.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DiningTable t where t.id = :id")
    Optional<DiningTable> findByIdForUpdate(@Param("id") Long id);

    Optional<DiningTable> findByNumber(int number);

    boolean existsByNumber(int number);

    /** Siguiente número de ticket (secuencia continua, no se reinicia por día; D62). */
    @Query(nativeQuery = true, value = "SELECT nextval('tab_ticket_seq')")
    long nextTicketNumber();
}
