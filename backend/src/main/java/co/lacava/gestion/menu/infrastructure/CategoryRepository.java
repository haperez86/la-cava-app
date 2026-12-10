package co.lacava.gestion.menu.infrastructure;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.menu.domain.Category;
import jakarta.persistence.LockModeType;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    /**
     * Lee la categoría bloqueándola (PESSIMISTIC_WRITE). Orden de bloqueo global del menú: CATEGORÍA primero,
     * PRODUCTOS después en id ascendente; así renombrar una categoría y mover un producto a ella se serializan.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> findByIdForUpdate(@Param("id") Long id);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    List<Category> findAllByOrderByNameAsc();
}
