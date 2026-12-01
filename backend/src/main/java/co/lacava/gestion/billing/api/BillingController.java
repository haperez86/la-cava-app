package co.lacava.gestion.billing.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.billing.application.BillSummary;
import co.lacava.gestion.billing.application.BillView;
import co.lacava.gestion.billing.application.BillingService;
import co.lacava.gestion.billing.application.OpenAccountView;
import co.lacava.gestion.billing.application.PayCommand;
import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.shared.idempotency.IdempotencyService;
import co.lacava.gestion.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/** LCV-HU-17: cuentas por cobrar y cobro de la cuenta de una mesa (D46). */
@RestController
@RequestMapping("/api/v1/billing")
@Tag(name = "Facturación")
class BillingController {

    private final BillingService billing;

    private final IdempotencyService idempotency;

    BillingController(BillingService billing, IdempotencyService idempotency) {
        this.idempotency = idempotency;
        this.billing = billing;
    }

    @GetMapping("/open-accounts")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Mesas con cuenta abierta: ítems consolidados, total y pedidos no entregados")
    List<OpenAccountView> openAccounts() {
        return billing.openAccounts();
    }

    @PostMapping("/tables/{tableId}/pay")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Cobra la cuenta completa de la mesa y emite la factura; 409 sin caja abierta o sin saldo; "
            + "422 por validaciones del pago. Cabecera opcional Idempotency-Key: un reintento con la misma clave "
            + "devuelve la factura original (Idempotency-Replayed: true); con otro cuerpo: 422")
    @ApiResponse(responseCode = "201", description = "Factura emitida (o réplica de la respuesta original)", content = @Content(schema = @Schema(implementation = BillView.class)))
    @ApiResponse(responseCode = "400", description = "Idempotency-Key inválida (vacía o de más de 80 caracteres)")
    @ApiResponse(responseCode = "422", description = "La clave de idempotencia ya se usó con otra solicitud, o validación de negocio")
    ResponseEntity<Object> pay(@PathVariable long tableId, @Valid @RequestBody PayRequest request,
            @Parameter(in = ParameterIn.HEADER, name = IdempotencyService.KEY_HEADER, required = false, description = "Clave opcional (1-80 caracteres) para reintentos seguros") @RequestHeader(name = IdempotencyService.KEY_HEADER, required = false) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt) {
        long cashierId = CurrentUser.id(jwt);
        PayCommand command = new PayCommand(request.paymentMethod(), request.receivedAmount(),
                request.approvalCode(), request.transferReference(), request.customerName(), request.customerDoc(),
                request.customerEmail());
        if (idempotencyKey == null) {
            return ResponseEntity.status(HttpStatus.CREATED).body(billing.pay(tableId, command, cashierId));
        }
        return idempotency.execute(idempotencyKey, cashierId, "BILL_PAY", String.valueOf(tableId), request,
                HttpStatus.CREATED, () -> billing.pay(tableId, command, cashierId)).toResponse();
    }

    @GetMapping("/bills")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Facturas emitidas entre from y to (hora de Bogotá, por defecto hoy), la más reciente primero")
    List<BillSummary> bills(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return billing.list(from, to);
    }

    @GetMapping("/bills/{number}")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Factura completa para imprimir o reimprimir; 404 si no existe")
    BillView bill(@PathVariable String number) {
        return billing.detail(number);
    }

    record PayRequest(
            @NotNull(message = "Selecciona el medio de pago.") PaymentMethod paymentMethod,
            BigDecimal receivedAmount,
            String approvalCode,
            String transferReference,
            String customerName,
            String customerDoc,
            String customerEmail) {
    }
}
