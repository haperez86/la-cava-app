package co.lacava.gestion.menu.infrastructure;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import co.lacava.gestion.menu.domain.Category;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    List<Category> findAllByOrderByNameAsc();
}
