package co.lacava.gestion.reports.api;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.reports.application.DashboardService;
import co.lacava.gestion.reports.application.DashboardView;
import co.lacava.gestion.reports.application.ExcelExportService;
import co.lacava.gestion.reports.application.MonthlyReportService;
import co.lacava.gestion.reports.application.MonthlyReportView;
import co.lacava.gestion.reports.application.ReportPeriod;
import co.lacava.gestion.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** LCV-HU-19: indicadores del dashboard (D48). LCV-HU-20: informe mensual y su Excel (D49). */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Informes")
class ReportController {

    private final DashboardService dashboard;
    private final MonthlyReportService monthly;
    private final ExcelExportService excel;

    ReportController(DashboardService dashboard, MonthlyReportService monthly, ExcelExportService excel) {
        this.dashboard = dashboard;
        this.monthly = monthly;
        this.excel = excel;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Ventas de hoy, pedidos activos, mesas ocupadas y por cobrar; solo para el Administrador "
            + "también el producto más vendido del mes y las alertas de inventario (clave admin)")
    DashboardView dashboard(Authentication authentication) {
        return dashboard.dashboard(CurrentUser.hasRole(authentication, "ADMIN"));
    }

    @GetMapping("/monthly")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Pedidos, consumo, recaudado, saldo por cobrar, top 10 de productos, medios de pago y "
            + "detalle de facturas del mes (month=AAAA-MM) o del rango from/to; sin parámetros, el mes en curso")
    MonthlyReportView monthly(@RequestParam(required = false) String month,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return monthly.report(month, from, to);
    }

    @GetMapping("/monthly.xlsx")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Excel (.xlsx) con las hojas Resumen, Top productos y Detalle del mismo periodo")
    ResponseEntity<byte[]> monthlyExcel(@RequestParam(required = false) String month,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReportPeriod period = monthly.period(month, from, to);
        ExcelExportService.ExcelFile file = excel.export(period, monthly.report(period));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(ExcelExportService.CONTENT_TYPE))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.filename()).build().toString())
                .body(file.content());
    }
}
