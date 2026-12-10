package co.lacava.gestion.menu.infrastructure;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.menu.domain.ComboOptionGroup;

public interface ComboOptionGroupRepository extends JpaRepository<ComboOptionGroup, Long> {

    List<ComboOptionGroup> findByComboIdOrderBySortOrderAscIdAsc(Long comboId);

    List<ComboOptionGroup> findByComboIdInOrderBySortOrderAscIdAsc(Collection<Long> comboIds);

    boolean existsByComboId(Long comboId);

    @Query("select distinct g.comboId from ComboOptionGroup g where g.comboId in :ids")
    List<Long> findComboIdsIn(@Param("ids") Collection<Long> ids);

    /** Borra las opciones de todos los grupos del combo; los grupos se borran después. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ComboOption o where o.groupId in (select g.id from ComboOptionGroup g where g.comboId = :comboId)")
    void deleteOptionsByComboId(@Param("comboId") Long comboId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ComboOptionGroup g where g.comboId = :comboId")
    void deleteByComboId(@Param("comboId") Long comboId);
}
