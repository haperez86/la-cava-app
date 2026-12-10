package co.lacava.gestion.menu.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import co.lacava.gestion.menu.domain.Product;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    boolean existsByCategoryId(Long categoryId);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    Optional<Product> findByNameIgnoreCase(String name);

    /** Nombres de temporada distintos de los productos activos, ordenados (filtro de inventario, D34). */
    @Query("""
            select distinct p.seasonName from Product p
            where p.active = true and p.tracksStock = true and p.seasonName is not null
            order by p.seasonName
            """)
    List<String> findActiveSeasonNames();

    /**
     * Bloquea (PESSIMISTIC_WRITE) las filas de producto dadas en orden ascendente de id: toda escritura de
     * composición toma así los mismos bloqueos en el mismo orden y no hay interbloqueos (D76).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id in :ids order by p.id")
    List<Product> lockAllByIdOrderById(@Param("ids") Collection<Long> ids);

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = "category")
    Optional<Product> findById(Long id);
}
