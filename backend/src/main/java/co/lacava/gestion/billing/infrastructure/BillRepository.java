package co.lacava.gestion.billing.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import co.lacava.gestion.billing.domain.Bill;

public interface BillRepository extends JpaRepository<Bill, Long> {

    /** Siguiente consecutivo de factura (un solo contador para todo el negocio, D46). */
    @Query(nativeQuery = true, value = "SELECT nextval('bill_number_seq')")
    long nextNumber();

    Optional<Bill> findByNumber(String number);

    /** Facturas emitidas en {@code [from, to)}, de la más reciente a la más antigua (D47). */
    List<Bill> findByCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtDescIdDesc(Instant from,
            Instant to);
}
