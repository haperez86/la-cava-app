package co.lacava.gestion.tables.infrastructure;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import co.lacava.gestion.tables.domain.DiningTable;
import co.lacava.gestion.tables.domain.TableKind;

public interface DiningTableRepository extends JpaRepository<DiningTable, Long> {

    List<DiningTable> findByKindOrderByNumberAsc(TableKind kind);

    List<DiningTable> findByKindAndActiveTrueOrderByNumberAsc(TableKind kind);

    /** Cuentas de cliente sin cobrar, por ticket. */
    List<DiningTable> findByKindAndClosedAtIsNullOrderByTicketNumberAsc(TableKind kind);

    Optional<DiningTable> findByNumber(int number);

    boolean existsByNumber(int number);

    /** Siguiente número de ticket (secuencia continua, no se reinicia por día; D62). */
    @Query(nativeQuery = true, value = "SELECT nextval('tab_ticket_seq')")
    long nextTicketNumber();
}
