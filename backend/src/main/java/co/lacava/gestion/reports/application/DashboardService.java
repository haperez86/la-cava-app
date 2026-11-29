package co.lacava.gestion.reports.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.inventory.application.InventorySummary;
import co.lacava.gestion.inventory.application.InventoryViewService;
import co.lacava.gestion.orders.application.OrderQueryService;
import co.lacava.gestion.orders.application.OrderView;
import co.lacava.gestion.reports.infrastructure.ReportQueries;
import co.lacava.gestion.reports.infrastructure.ReportQueries.ActiveOrders;
import co.lacava.gestion.reports.infrastructure.ReportQueries.AmountCount;
import co.lacava.gestion.reports.infrastructure.ReportQueries.TableOccupancy;
import co.lacava.gestion.tables.application.TableService;
import co.lacava.gestion.tables.application.TableView;

/**
 * Dashboard (LCV-HU-19, D48). "Hoy" y "mes en curso" salen del {@link Clock} en la zona de negocio (D16). Las alertas
 * de inventario reutilizan {@link InventoryViewService#summary()} (D34) para que coincidan con la pantalla de
 * inventario.
 */
@Service
public class DashboardService {

    private static final int TABLE_LIMIT = 8;
    private static final int ACTIVITY_LIMIT = 6;

    private final ReportQueries queries;
    private final InventoryViewService inventory;
    private final TableService tables;
    private final OrderQueryService orders;
    private final Clock clock;
    private final ZoneId businessZone;

    public DashboardService(ReportQueries queries, InventoryViewService inventory, TableService tables,
            OrderQueryService orders, Clock clock, ZoneId businessZone) {
        this.queries = queries;
        this.inventory = inventory;
        this.tables = tables;
        this.orders = orders;
        this.clock = clock;
        this.businessZone = businessZone;
    }

    @Transactional(readOnly = true)
    public DashboardView dashboard(boolean admin) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), businessZone);
        Instant dayStart = today.atStartOfDay(businessZone).toInstant();
        Instant dayEnd = today.plusDays(1).atStartOfDay(businessZone).toInstant();
        AmountCount sales = queries.billsBetween(dayStart, dayEnd);
        ActiveOrders active = queries.activeOrders();
        TableOccupancy tables = queries.tableOccupancy();
        AmountCount receivable = queries.receivable();
        DashboardView.AdminSection adminSection = admin ? adminSection(today) : null;
        List<TableView> tableStates = this.tables.list().stream().limit(TABLE_LIMIT).toList();
        List<DashboardView.RecentOrder> activity = orders.search(null, null, null, null,
                PageRequest.of(0, ACTIVITY_LIMIT)).getContent().stream().map(DashboardService::recent).toList();
        return new DashboardView(new DashboardView.SalesToday(sales.amount(), sales.count()),
                new DashboardView.ActiveOrders(active.total(), active.ready()),
                new DashboardView.OccupiedTables(tables.occupied(), tables.total()),
                new DashboardView.Receivable(receivable.amount(), receivable.count()), tableStates, activity,
                adminSection);
    }

    private static DashboardView.RecentOrder recent(OrderView order) {
        return new DashboardView.RecentOrder(order.id(), order.tableNumber(), order.waiterName(), order.createdAt(),
                order.status(), order.total());
    }

    private DashboardView.AdminSection adminSection(LocalDate today) {
        LocalDate monthStart = today.withDayOfMonth(1);
        Instant from = monthStart.atStartOfDay(businessZone).toInstant();
        Instant to = monthStart.plusMonths(1).atStartOfDay(businessZone).toInstant();
        DashboardView.TopProduct top = queries.topProduct(from, to)
                .map(p -> new DashboardView.TopProduct(p.productId(), p.name(), p.units(), p.value())).orElse(null);
        InventorySummary summary = inventory.summary();
        return new DashboardView.AdminSection(top, summary.outOfStock(), summary.expiring(),
                inventory.productsWithExpired());
    }
}
