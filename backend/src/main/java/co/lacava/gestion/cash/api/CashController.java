package co.lacava.gestion.cash.api;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.cash.application.CashCountInput;
import co.lacava.gestion.cash.application.CashMovementView;
import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.cash.application.CashSessionView;
import co.lacava.gestion.cash.application.ReconciliationBillView;
import co.lacava.gestion.cash.domain.CashMovementType;
import co.lacava.gestion.cash.domain.ReconciledMethod;
import co.lacava.gestion.cash.domain.ReconciliationBucket;
import co.lacava.gestion.shared.api.PageResponse;
import co.lacava.gestion.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * LCV-HU-16: turno de caja, movimientos, arqueo y cierre (D44). HU-30 (D52): solo el Administrador opera el turno;
 * el Cajero solo consulta el turno vigente (GET /current) para poder cobrar.
 */
@RestController
@RequestMapping("/api/v1/cash")
@Tag(name = "Caja")
class CashController {

    private final CashService cashService;

    CashController(CashService cashService) {
        this.cashService = cashService;
    }

    @GetMapping("/current")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Turno abierto con su resumen, o 204 si la caja está cerrada")
    ResponseEntity<CashSessionView> current() {
        return cashService.current()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Abre un turno de caja con su base inicial; 409 si ya hay uno abierto")
    CashSessionView open(@Valid @RequestBody OpenSessionRequest request, @AuthenticationPrincipal Jwt jwt) {
        return cashService.open(request.openingAmount(), CurrentUser.id(jwt));
    }

    @PostMapping("/current/movements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Registra una entrada o salida de efectivo del turno abierto; 409 sin turno")
    CashMovementView addMovement(@Valid @RequestBody MovementRequest request, @AuthenticationPrincipal Jwt jwt) {
        return cashService.addMovement(request.type(), request.amount(), request.reason(), CurrentUser.id(jwt));
    }

    @PutMapping("/current/count")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Guarda el conteo por denominación y lo reportado por cada medio digital; devuelve "
            + "contado, esperado, diferencias y estado por medio")
    CashSessionView saveCount(@Valid @RequestBody CountRequest request) {
        return cashService.saveCount(request.counts().stream()
                .map(count -> new CashCountInput(count.denomination(), count.quantity()))
                .toList(), request.reportedByBucket());
    }

    @GetMapping("/sessions/{id}/reconciliations/{method}/bills")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Facturas del turno por medio (TRANSFER, CARD, NEQUI o DAVIPLATA; legacy=true para las transferencias históricas), la más reciente primero, para revisarlas")
    PageResponse<ReconciliationBillView> reconciliationBills(@PathVariable long id,
            @PathVariable ReconciledMethod method, @RequestParam(defaultValue = "false") boolean legacy,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(cashService.reconciliationBills(id, method, legacy, Math.max(page, 0),
                Math.min(Math.max(size, 1), 100)), bill -> bill);
    }

    @PostMapping("/current/close")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Cierra el turno con el último conteo guardado; 409 si no hay conteo")
    CashSessionView close(@AuthenticationPrincipal Jwt jwt) {
        return cashService.close(CurrentUser.id(jwt));
    }

    record OpenSessionRequest(
            @NotNull(message = "La base inicial es obligatoria.")
            @Positive(message = "La base inicial debe ser mayor que cero.")
            @Digits(integer = 12, fraction = 2, message = "La base inicial admite máximo 12 enteros y 2 decimales.")
            BigDecimal openingAmount) {
    }

    record MovementRequest(
            @NotNull(message = "Selecciona el tipo de movimiento.") CashMovementType type,
            @NotNull(message = "El valor es obligatorio.")
            @Positive(message = "El valor debe ser mayor que cero.")
            @Digits(integer = 12, fraction = 2, message = "El valor admite máximo 12 enteros y 2 decimales.")
            BigDecimal amount,
            @NotBlank(message = "Indica el concepto del movimiento.")
            @Size(max = 120, message = "El concepto admite máximo 120 caracteres.")
            String reason) {
    }

    record CountRequest(
            @NotNull(message = "El conteo es obligatorio.")
            List<@NotNull(message = "La línea del conteo es obligatoria.") @Valid CountInput> counts,
            @PositiveOrZero(message = "El total reportado por datáfono no puede ser negativo.")
            @Digits(integer = 12, fraction = 2, message = "El total reportado admite máximo 12 enteros y 2 decimales.")
            BigDecimal cardReported,
            @PositiveOrZero(message = "El total reportado por transferencias no puede ser negativo.")
            @Digits(integer = 12, fraction = 2, message = "El total reportado admite máximo 12 enteros y 2 decimales.")
            BigDecimal transferReported,
            @PositiveOrZero(message = "El total reportado por Nequi no puede ser negativo.")
            @Digits(integer = 12, fraction = 2, message = "El total reportado admite máximo 12 enteros y 2 decimales.")
            BigDecimal nequiReported,
            @PositiveOrZero(message = "El total reportado por Daviplata no puede ser negativo.")
            @Digits(integer = 12, fraction = 2, message = "El total reportado admite máximo 12 enteros y 2 decimales.")
            BigDecimal daviplataReported,
            @PositiveOrZero(message = "El total reportado por transferencias sin especificar no puede ser negativo.")
            @Digits(integer = 12, fraction = 2, message = "El total reportado admite máximo 12 enteros y 2 decimales.")
            BigDecimal legacyTransferReported) {

        /** Reportado por balde; un valor ausente significa pendiente. */
        Map<ReconciliationBucket, BigDecimal> reportedByBucket() {
            Map<ReconciliationBucket, BigDecimal> reported = new HashMap<>();
            reported.put(new ReconciliationBucket(ReconciledMethod.CARD, false), cardReported);
            reported.put(new ReconciliationBucket(ReconciledMethod.TRANSFER, false), transferReported);
            reported.put(new ReconciliationBucket(ReconciledMethod.NEQUI, false), nequiReported);
            reported.put(new ReconciliationBucket(ReconciledMethod.DAVIPLATA, false), daviplataReported);
            reported.put(ReconciliationBucket.LEGACY_TRANSFER, legacyTransferReported);
            return reported;
        }
    }

    record CountInput(int denomination,
            @Min(value = 0, message = "La cantidad contada no puede ser negativa.") int quantity) {
    }
}
