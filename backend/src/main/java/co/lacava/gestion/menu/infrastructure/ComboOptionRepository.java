package co.lacava.gestion.menu.infrastructure;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import co.lacava.gestion.menu.domain.ComboOption;

public interface ComboOptionRepository extends JpaRepository<ComboOption, Long> {

    List<ComboOption> findByGroupIdInOrderBySortOrderAscIdAsc(Collection<Long> groupIds);

    boolean existsByProductId(Long productId);
}
