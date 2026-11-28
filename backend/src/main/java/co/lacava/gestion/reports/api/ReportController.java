package co.lacava.gestion.reports.api;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.reports.application.DashboardService;
import co.lacava.gestion.reports.application.DashboardView;
import co.lacava.gestion.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** LCV-HU-19: indicadores del dashboard (D48). */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Informes")
class ReportController {

    private final DashboardService dashboard;

    ReportController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Ventas de hoy, pedidos activos, mesas ocupadas y por cobrar; solo para el Administrador "
            + "también el producto más vendido del mes y las alertas de inventario (clave admin)")
    DashboardView dashboard(Authentication authentication) {
        return dashboard.dashboard(CurrentUser.hasRole(authentication, "ADMIN"));
    }
}
