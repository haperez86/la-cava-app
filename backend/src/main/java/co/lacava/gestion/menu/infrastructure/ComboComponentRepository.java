package co.lacava.gestion.menu.infrastructure;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import co.lacava.gestion.menu.domain.ComboComponent;

public interface ComboComponentRepository extends JpaRepository<ComboComponent, Long> {

    List<ComboComponent> findByComboIdOrderBySortOrderAscIdAsc(Long comboId);

    List<ComboComponent> findByComboIdInOrderBySortOrderAscIdAsc(Collection<Long> comboIds);

    boolean existsByComboId(Long comboId);

    boolean existsByComponentId(Long componentId);

    @Query("select distinct c.comboId from ComboComponent c where c.comboId in :ids")
    List<Long> findComboIdsIn(@Param("ids") Collection<Long> ids);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ComboComponent c where c.comboId = :comboId")
    void deleteByComboId(@Param("comboId") Long comboId);
}
