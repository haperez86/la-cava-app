package co.lacava.gestion.billing.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import co.lacava.gestion.billing.domain.Bill;

public interface BillRepository extends JpaRepository<Bill, Long> {

    /** Siguiente consecutivo de factura (un solo contador para todo el negocio, D46). */
    @Query(nativeQuery = true, value = "SELECT nextval('bill_number_seq')")
    long nextNumber();
}
