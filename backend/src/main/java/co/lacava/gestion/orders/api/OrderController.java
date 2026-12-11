package co.lacava.gestion.orders.api;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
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

import co.lacava.gestion.orders.application.OrderQueryService;
import co.lacava.gestion.orders.application.OrderService;
import co.lacava.gestion.orders.application.OrderSummary;
import co.lacava.gestion.orders.application.OrderView;
import co.lacava.gestion.shared.api.PageResponse;
import co.lacava.gestion.shared.idempotency.IdempotencyService;
import co.lacava.gestion.shared.security.CurrentUser;
import co.lacava.gestion.users.domain.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/** LCV-HU-10: crear y consultar pedidos. */
@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Pedidos")
class OrderController {

    private final OrderService orderService;

    private final OrderQueryService queries;

    private final IdempotencyService idempotency;

    OrderController(OrderService orderService, OrderQueryService queries, IdempotencyService idempotency) {
        this.idempotency = idempotency;
        this.orderService = orderService;
        this.queries = queries;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Pedidos del más reciente al más antiguo; filtros status, q (número de pedido o mesa si es "
            + "numérico, mesero si es texto) y fechas from/to; paginado")
    PageResponse<OrderView> list(@RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.of(queries.search(status, q, from, to, pageable), order -> order);
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Contadores por estado (all, PENDING, ...) con q/from/to e ignorando status")
    OrderSummary summary(@RequestParam(required = false) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return queries.summary(q, from, to);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Cancela un pedido PENDING con motivo (1-120) y devuelve el stock a sus lotes; otro estado: 409")
    OrderView cancel(@PathVariable long id, @RequestBody CancelOrderRequest request, @AuthenticationPrincipal Jwt jwt) {
        return orderService.cancel(id, request.reason(), CurrentUser.id(jwt));
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAnyRole('ADMIN', 'KITCHEN')")
    @Operation(summary = "Inicia la preparación: PENDING → IN_PREPARATION con startedAt; otro estado: 409")
    OrderView start(@PathVariable long id) {
        return orderService.start(id);
    }

    @PostMapping("/{id}/ready")
    @PreAuthorize("hasAnyRole('ADMIN', 'KITCHEN', 'WAITER')")
    @Operation(summary = "Marca el pedido listo: PENDING o IN_PREPARATION → READY con readyAt, sin aviso; mesero solo "
            + "los suyos (404 si es ajeno); otro estado: 409")
    OrderView ready(@PathVariable long id, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        return orderService.ready(id, CurrentUser.id(jwt), roleOf(authentication));
    }

    @PostMapping("/{id}/notify-again")
    @PreAuthorize("hasAnyRole('ADMIN', 'KITCHEN')")
    @Operation(summary = "Reenvía el aviso al mesero (crea uno nuevo); solo en READY, otro estado: 409")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void notifyAgain(@PathVariable long id) {
        orderService.notifyAgain(id);
    }

    @PostMapping("/{id}/deliver")
    @PreAuthorize("hasAnyRole('ADMIN', 'WAITER')")
    @Operation(summary = "Entrega: READY → DELIVERED y marca leídos sus avisos; mesero solo los suyos (404 si es "
            + "ajeno); otro estado: 409")
    OrderView deliver(@PathVariable long id, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        return orderService.deliver(id, CurrentUser.id(jwt), roleOf(authentication));
    }

    @GetMapping("/mine")
    @PreAuthorize("hasRole('WAITER')")
    @Operation(summary = "Pedidos propios del mesero no entregados (PENDING, IN_PREPARATION, READY)")
    List<OrderView> mine(@AuthenticationPrincipal Jwt jwt) {
        return orderService.mine(CurrentUser.id(jwt));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'WAITER')")
    @Operation(summary = "Crea un pedido PENDING consumiendo lotes en FEFO; mesero: tableCode = tablePass de resolve; "
            + "422 si un producto no está disponible o no alcanza. Cabecera opcional Idempotency-Key: un reintento "
            + "con la misma clave devuelve la respuesta original (Idempotency-Replayed: true); con otro cuerpo: 422")
    @ApiResponse(responseCode = "201", description = "Pedido creado (o réplica de la respuesta original)", content = @Content(schema = @Schema(implementation = OrderView.class)))
    @ApiResponse(responseCode = "400", description = "Idempotency-Key inválida (vacía o de más de 80 caracteres)")
    @ApiResponse(responseCode = "422", description = "La clave de idempotencia ya se usó con otra solicitud, o validación de negocio")
    ResponseEntity<Object> create(@RequestBody CreateOrderRequest request,
            @Parameter(in = ParameterIn.HEADER, name = IdempotencyService.KEY_HEADER, required = false, description = "Clave opcional (1-80 caracteres) para reintentos seguros") @RequestHeader(name = IdempotencyService.KEY_HEADER, required = false) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        long actorId = CurrentUser.id(jwt);
        Role role = roleOf(authentication);
        if (idempotencyKey == null) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(orderService.create(request.toNewOrder(), actorId, role));
        }
        // tableCode no entra en el hash: el comprobante de mesa se renueva y no cambia el contenido del pedido.
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("tableId", request.tableId());
        canonical.put("waiterId", request.waiterId());
        canonical.put("items", canonicalItems(request.items()));
        canonical.put("note", request.note());
        return idempotency.execute(idempotencyKey, actorId, "ORDER_CREATE", "", canonical, HttpStatus.CREATED,
                () -> orderService.create(request.toNewOrder(), actorId, role)).toResponse();
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Pedido con ítems y total; el mesero solo los suyos (404 si es ajeno)")
    OrderView get(@PathVariable long id, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        return orderService.get(id, CurrentUser.id(jwt), roleOf(authentication));
    }


    /**
     * Ítems para el hash de idempotencia: las selecciones entran ordenadas por (groupId, productId) para que el orden
     * en que llegan no cambie la huella. Sin selecciones el ítem se serializa igual que antes (sin el campo).
     */
    static List<Object> canonicalItems(List<CreateOrderRequest.ItemRequest> items) {
        if (items == null) {
            return null;
        }
        List<Object> result = new java.util.ArrayList<>();
        for (CreateOrderRequest.ItemRequest item : items) {
            if (item == null) {
                result.add(null);
                continue;
            }
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("productId", item.productId());
            map.put("quantity", item.quantity());
            map.put("note", item.note());
            if (item.selections() != null && !item.selections().isEmpty()) {
                map.put("selections", item.selections().stream()
                        .sorted(java.util.Comparator
                                .comparing((CreateOrderRequest.SelectionRequest s) -> s == null ? null : s.groupId(),
                                        java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()))
                                .thenComparing(s -> s == null ? null : s.productId(),
                                        java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())))
                        .toList());
            }
            result.add(map);
        }
        return result;
    }
    private static Role roleOf(Authentication authentication) {
        for (Role role : Role.values()) {
            if (CurrentUser.hasRole(authentication, role.name())) {
                return role;
            }
        }
        throw new org.springframework.security.access.AccessDeniedException("Sin rol");
    }
}
