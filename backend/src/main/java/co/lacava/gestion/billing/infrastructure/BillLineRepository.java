package co.lacava.gestion.billing.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import co.lacava.gestion.billing.domain.BillLine;

public interface BillLineRepository extends JpaRepository<BillLine, Long> {
}
