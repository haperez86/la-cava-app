package co.lacava.gestion.inventory.infrastructure;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import co.lacava.gestion.inventory.domain.OutputType;

public interface OutputTypeRepository extends JpaRepository<OutputType, Long> {

    List<OutputType> findAllByOrderByNameAsc();

    List<OutputType> findByActiveTrueOrderByNameAsc();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
