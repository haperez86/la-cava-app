package co.lacava.gestion.orders.infrastructure;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import co.lacava.gestion.orders.domain.OrderItemSelection;

public interface OrderItemSelectionRepository extends JpaRepository<OrderItemSelection, Long> {

    List<OrderItemSelection> findByOrderItemIdInOrderBySortOrderAscIdAsc(Collection<Long> orderItemIds);
}
