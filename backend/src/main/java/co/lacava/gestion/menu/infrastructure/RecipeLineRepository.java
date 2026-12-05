package co.lacava.gestion.menu.infrastructure;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.menu.domain.RecipeLine;

public interface RecipeLineRepository extends JpaRepository<RecipeLine, Long> {

    List<RecipeLine> findByProductIdOrderByIdAsc(Long productId);

    List<RecipeLine> findByProductIdInOrderByIdAsc(Collection<Long> productIds);

    boolean existsByProductId(Long productId);

    boolean existsByIngredientId(Long ingredientId);

    /** Borra la receta completa y vacía el contexto, para poder insertar las líneas nuevas sin chocar con la unicidad. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from RecipeLine l where l.productId = :productId")
    void deleteByProductId(@Param("productId") Long productId);
}
