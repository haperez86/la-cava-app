package co.lacava.gestion.orders.application;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.cash.application.OpenAccountsQuery;
import co.lacava.gestion.cash.application.OpenAccountsSummary;
import co.lacava.gestion.tables.application.TableOccupancy;

/**
 * Cuentas abiertas para el cierre de caja (S16): una por mesa o cuenta de cliente con pedidos PENDING, IN_PREPARATION,
 * READY o DELIVERED, con la suma de sus ítems. Reutiliza {@link OrderViews#occupancyByTable()}.
 */
@Component
public class OpenAccountsSummaryProvider implements OpenAccountsQuery {

    private final OrderViews views;

    public OpenAccountsSummaryProvider(OrderViews views) {
        this.views = views;
    }

    @Override
    @Transactional(readOnly = true)
    public OpenAccountsSummary summarize() {
        var occupancy = views.occupancyByTable().values();
        BigDecimal total = occupancy.stream().map(TableOccupancy::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OpenAccountsSummary(occupancy.size(), total.setScale(2, RoundingMode.HALF_UP));
    }
}
