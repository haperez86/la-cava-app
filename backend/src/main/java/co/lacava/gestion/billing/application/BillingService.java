package co.lacava.gestion.billing.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.billing.domain.Bill;
import co.lacava.gestion.billing.domain.BillLine;
import co.lacava.gestion.shared.AccountLabels;
import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.billing.infrastructure.BillLineRepository;
import co.lacava.gestion.billing.infrastructure.BillRepository;
import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.orders.application.OrderItemView;
import co.lacava.gestion.orders.application.OrderService;
import co.lacava.gestion.orders.application.OrderView;
import co.lacava.gestion.orders.application.OrderViews;
import co.lacava.gestion.orders.domain.OrderStatus;
import co.lacava.gestion.orders.infrastructure.CustomerOrderRepository;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.InvalidFieldsException;
import co.lacava.gestion.shared.error.Problems;
import co.lacava.gestion.tables.domain.DiningTable;
import co.lacava.gestion.tables.infrastructure.DiningTableRepository;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.infrastructure.AppUserRepository;

/** Cuentas por cobrar y cobro de la cuenta completa de una mesa (LCV-HU-17, D14, D46). */
@Service
public class BillingService {

    public static final String NO_ORDERS = "La mesa no tiene pedidos abiertos para cobrar.";
    public static final String RECEIVED_REQUIRED = "Indica el valor recibido.";
    public static final String RECEIVED_BELOW_TOTAL = "El valor recibido es menor que el total.";
    public static final String AMOUNT_DECIMALS = "El valor admite máximo 2 decimales.";
    public static final String AMOUNT_TOO_LARGE = "El valor es demasiado grande.";
    public static final String APPROVAL_REQUIRED = "Indica el código de aprobación del datáfono.";
    public static final String APPROVAL_TOO_LONG = "El código de aprobación admite máximo 40 caracteres.";
    public static final String TRANSFER_REFERENCE_REQUIRED = "Indica la referencia de la transferencia.";
    public static final String REFERENCE_REQUIRED = "Indica la referencia del pago de %s.";
    public static final String TRANSFER_REFERENCE_TOO_LONG = "La referencia de la transferencia admite máximo 40 caracteres.";
    public static final String NAME_TOO_LONG = "El nombre admite máximo 80 caracteres.";
    public static final String DOC_TOO_LONG = "El documento admite máximo 20 caracteres.";
    public static final String EMAIL_INVALID = "El correo no es válido.";
    public static final String BILL_NOT_FOUND = "La factura no existe.";
    public static final String RANGE_INVALID = "La fecha inicial no puede ser posterior a la final.";

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final CustomerOrderRepository orders;
    private final OrderViews views;
    private final OrderService orderService;
    private final CashService cash;
    private final BillRepository bills;
    private final BillLineRepository billLines;
    private final AppUserRepository users;
    private final DiningTableRepository tables;
    private final BusinessProperties business;
    private final Clock clock;
    private final ZoneId businessZone;

    public BillingService(CustomerOrderRepository orders, OrderViews views, OrderService orderService,
            CashService cash, BillRepository bills, BillLineRepository billLines, AppUserRepository users,
            DiningTableRepository tables, BusinessProperties business, Clock clock, ZoneId businessZone) {
        this.tables = tables;
        this.business = business;
        this.orders = orders;
        this.views = views;
        this.orderService = orderService;
        this.cash = cash;
        this.bills = bills;
        this.billLines = billLines;
        this.users = users;
        this.clock = clock;
        this.businessZone = businessZone;
    }

    /**
     * Cuentas abiertas (CA2): ítems consolidados, total y pedidos aún no entregados; primero las mesas por número y
     * luego las cuentas de cliente por ticket (HU-35 CA4).
     */
    @Transactional(readOnly = true)
    public List<OpenAccountView> openAccounts() {
        List<OrderView> open = views.of(orders.findByStatusInOrderByCreatedAtAscIdAsc(OrderStatus.OPEN));
        Map<Long, List<OrderView>> byTable = new LinkedHashMap<>();
        for (OrderView order : open) {
            byTable.computeIfAbsent(order.tableId(), id -> new ArrayList<>()).add(order);
        }
        Map<Long, DiningTable> tabs = tables.findAllById(byTable.keySet()).stream().filter(DiningTable::isTab)
                .collect(Collectors.toMap(DiningTable::getId, t -> t));
        return byTable.entrySet().stream()
                .map(e -> account(e.getKey(), e.getValue(), tabs.get(e.getKey())))
                .sorted(Comparator.comparing((OpenAccountView a) -> a.ticketNumber() != null)
                        .thenComparingInt(OpenAccountView::tableNumber)
                        .thenComparing(a -> a.ticketNumber() == null ? 0L : a.ticketNumber()))
                .toList();
    }

    /**
     * Cobra la cuenta completa de la mesa en una sola transacción (CA4): bloquea el turno y los pedidos abiertos,
     * crea la factura con líneas consolidadas, pasa los pedidos a {@code CLOSED} y publica {@code order-changed}
     * después del commit. Sin turno → 409; mesa sin pedidos abiertos (o ya cobrada por otro) → 409; datos de pago
     * inválidos → 422 en el campo.
     */
    @Transactional
    public BillView pay(long tableId, PayCommand command, long cashierId) {
        // Orden único de bloqueos (S16): turno de caja (exclusivo aquí; no toma el consultivo de pedidos, que va antes en crear/cancelar/abrir/cerrar) → dining_table →
        // pedidos abiertos (→ producto → lotes al crear). Nunca se promueve un bloqueo compartido a exclusivo.
        long sessionId = cash.lockOpenSessionId();
        DiningTable account = tables.findByIdForUpdate(tableId).orElse(null);
        List<OrderView> open = orderService.lockOpenOrders(tableId);
        if (open.isEmpty()) {
            throw BusinessException.conflict(NO_ORDERS);
        }
        List<AccountLine> lines = consolidate(open);
        BigDecimal total = lines.stream().map(AccountLine::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        Payment payment = validate(command, total);

        Instant now = clock.instant();
        Bill bill = bills.saveAndFlush(new Bill(billNumber(now), tableId, sessionId, cashierId,
                command.paymentMethod(), payment.approvalCode(), payment.transferReference(), payment.received(), payment.change(), total,
                payment.customerName(), payment.customerDoc(), payment.customerEmail(), now));
        orderService.closeOrders(open.stream().map(OrderView::id).toList(), bill.getId());
        // HU-35 CA5: la cuenta de cliente se cierra en la misma transacción del cobro y deja de listarse.
        if (account != null && account.isTab()) {
            account.close(now);
        }
        billLines.saveAll(lines.stream()
                .map(l -> new BillLine(bill.getId(), l.productId(), l.productName(), l.unitPrice(), l.quantity(),
                        l.subtotal()))
                .toList());

        AppUser cashier = users.findById(cashierId)
                .orElseThrow(() -> BusinessException.unauthorized("El usuario de la sesión no existe."));
        return new BillView(bill.getId(), bill.getNumber(), tableId, open.getFirst().tableNumber(),
                bill.getPaymentMethod(), bill.isLegacyTransfer(), bill.getApprovalCode(), bill.getTransferReference(),
                bill.getReceivedAmount(), bill.getChangeAmount(), total, bill.getCustomerName(), bill.getCustomerDoc(), bill.getCustomerEmail(),
                cashier.getFullName(), now, lines,
                open.stream().map(OrderView::waiterName).distinct().toList(), business,
                open.getFirst().accountLabel());
    }

    /**
     * Facturas emitidas entre {@code from} y {@code to} (inclusivas, hora de Bogotá), de la más reciente a la más
     * antigua (D47). Sin fechas: hoy según el {@code Clock}. Solo con {@code from} llega hasta hoy; solo con
     * {@code to}, ese día.
     */
    @Transactional(readOnly = true)
    public List<BillSummary> list(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock.withZone(businessZone));
        LocalDate start = from != null ? from : (to != null ? to : today);
        LocalDate end = to != null ? to : (start.isAfter(today) ? start : today);
        if (start.isAfter(end)) {
            throw new InvalidFieldsException(List.of(new FieldError("from", RANGE_INVALID)));
        }
        List<Bill> found = bills.findByCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtDescIdDesc(
                start.atStartOfDay(businessZone).toInstant(), end.plusDays(1).atStartOfDay(businessZone).toInstant());
        Map<Long, String> cashiers = users.findAllById(found.stream().map(Bill::getCashierId).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
        Map<Long, DiningTable> accounts = tables.findAllById(found.stream().map(Bill::getTableId).distinct().toList())
                .stream().collect(Collectors.toMap(DiningTable::getId, t -> t));
        return found.stream()
                .map(b -> new BillSummary(b.getNumber(), numberOf(accounts.get(b.getTableId())),
                        b.getPaymentMethod(), b.isLegacyTransfer(), b.getTotal(), cashiers.get(b.getCashierId()), b.getCustomerName(),
                        b.getCreatedAt(), labelOf(accounts.get(b.getTableId()))))
                .toList();
    }

    /** Factura completa por número, lista para imprimir o reimprimir (D47); inexistente → 404. */
    @Transactional(readOnly = true)
    public BillView detail(String number) {
        Bill bill = bills.findByNumber(number).orElseThrow(() -> BusinessException.notFound(BILL_NOT_FOUND));
        List<OrderView> billed = views.of(orders.findByBillIdOrderByCreatedAtAscIdAsc(bill.getId()));
        List<AccountLine> lines = billLines.findByBillIdOrderByIdAsc(bill.getId()).stream()
                .map(l -> new AccountLine(l.getProductId(), l.getProductName(), l.getUnitPrice(), l.getQuantity(),
                        l.getSubtotal()))
                .toList();
        String cashier = users.findById(bill.getCashierId()).map(AppUser::getFullName).orElse("");
        DiningTable account = tables.findById(bill.getTableId()).orElse(null);
        int tableNumber = billed.isEmpty() ? numberOf(account) : billed.getFirst().tableNumber();
        return new BillView(bill.getId(), bill.getNumber(), bill.getTableId(), tableNumber, bill.getPaymentMethod(),
                bill.isLegacyTransfer(), bill.getApprovalCode(), bill.getTransferReference(), bill.getReceivedAmount(), bill.getChangeAmount(),
                bill.getTotal(), bill.getCustomerName(), bill.getCustomerDoc(), bill.getCustomerEmail(), cashier, bill.getCreatedAt(),
                lines, billed.stream().map(OrderView::waiterName).distinct().toList(), business, labelOf(account));
    }

    private static int numberOf(DiningTable account) {
        return account == null ? 0 : account.displayNumber();
    }

    private static String labelOf(DiningTable account) {
        return account == null ? AccountLabels.of(false, null, null, null) : account.displayLabel();
    }

    /** {@code true} si ya hay alguna factura (idempotencia de los datos de ejemplo). */
    @Transactional(readOnly = true)
    public boolean hasAny() {
        return bills.count() > 0;
    }

    private OpenAccountView account(Long tableId, List<OrderView> tableOrders, DiningTable tab) {
        List<AccountLine> lines = consolidate(tableOrders);
        BigDecimal total = lines.stream().map(AccountLine::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        int undelivered = (int) tableOrders.stream().filter(o -> o.status() != OrderStatus.DELIVERED).count();
        return new OpenAccountView(tableId, tableOrders.getFirst().tableNumber(), lines, total, tableOrders.size(),
                undelivered, tab == null ? null : tab.getCustomerName(), tab == null ? null : tab.getTicketNumber());
    }

    /** Ítems de todos los pedidos sumados por producto y precio unitario, en el orden en que aparecen. */
    static List<AccountLine> consolidate(List<OrderView> tableOrders) {
        Map<String, AccountLine> merged = new LinkedHashMap<>();
        for (OrderView order : tableOrders) {
            for (OrderItemView item : order.items()) {
                merged.merge(item.productId() + "|" + item.unitPrice().toPlainString(),
                        new AccountLine(item.productId(), item.productName(), item.unitPrice(), item.quantity(),
                                item.subtotal()),
                        (a, b) -> new AccountLine(a.productId(), a.productName(), a.unitPrice(),
                                a.quantity() + b.quantity(), a.subtotal().add(b.subtotal())));
            }
        }
        return List.copyOf(merged.values());
    }

    /** {@code LC-<año en Bogotá>-<consecutivo de 5 dígitos>} (docs/02; el año sale del {@code Clock}). */
    private String billNumber(Instant now) {
        int year = now.atZone(businessZone).getYear();
        return "LC-%d-%05d".formatted(year, bills.nextNumber());
    }

    private record Payment(String approvalCode, String transferReference, BigDecimal received, BigDecimal change, String customerName,
            String customerDoc, String customerEmail) {
    }

    /** Validaciones de pago (CA3, D46): 422 con el error en el campo. */
    private static Payment validate(PayCommand command, BigDecimal total) {
        List<FieldError> errors = new ArrayList<>();
        PaymentMethod method = command.paymentMethod();
        String approval = null;
        String transferReference = null;
        BigDecimal received = null;
        BigDecimal change = null;
        if (method == PaymentMethod.CASH) {
            BigDecimal raw = command.receivedAmount();
            if (raw == null) {
                errors.add(new FieldError("receivedAmount", RECEIVED_REQUIRED));
            } else if (raw.stripTrailingZeros().scale() > 2) {
                errors.add(new FieldError("receivedAmount", AMOUNT_DECIMALS));
            } else if (raw.setScale(2, RoundingMode.UNNECESSARY).compareTo(MAX_AMOUNT) > 0) {
                errors.add(new FieldError("receivedAmount", AMOUNT_TOO_LARGE));
            } else if (raw.setScale(2, RoundingMode.UNNECESSARY).compareTo(total) < 0) {
                errors.add(new FieldError("receivedAmount", RECEIVED_BELOW_TOTAL));
            } else {
                received = raw.setScale(2, RoundingMode.UNNECESSARY);
                change = received.subtract(total);
            }
        } else if (method == PaymentMethod.CARD) {
            approval = blankToNull(command.approvalCode());
            if (approval == null) {
                errors.add(new FieldError("approvalCode", APPROVAL_REQUIRED));
            } else if (approval.length() > 40) {
                errors.add(new FieldError("approvalCode", APPROVAL_TOO_LONG));
            }
        } else if (method != null && method.requiresReference()) {
            // CA1 de HU-32 (D55): la referencia bancaria es obligatoria y queda en la factura. NEQUI y DAVIPLATA
            // (S1) se registran igual que TRANSFER: referencia obligatoria, sin código de aprobación (supuesto).
            transferReference = blankToNull(command.transferReference());
            if (transferReference == null) {
                errors.add(new FieldError("transferReference", method == PaymentMethod.TRANSFER
                        ? TRANSFER_REFERENCE_REQUIRED : REFERENCE_REQUIRED.formatted(method.label(false))));
            } else if (transferReference.length() > 40) {
                errors.add(new FieldError("transferReference", TRANSFER_REFERENCE_TOO_LONG));
            }
        }
        String name = blankToNull(command.customerName());
        String doc = blankToNull(command.customerDoc());
        String email = blankToNull(command.customerEmail());
        if (name != null && name.length() > 80) {
            errors.add(new FieldError("customerName", NAME_TOO_LONG));
        }
        if (doc != null && doc.length() > 20) {
            errors.add(new FieldError("customerDoc", DOC_TOO_LONG));
        }
        if (email != null && (email.length() > 120 || !EMAIL.matcher(email).matches())) {
            errors.add(new FieldError("customerEmail", EMAIL_INVALID));
        }
        if (!errors.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT, Problems.VALIDATION,
                    Map.of("errors", errors));
        }
        return new Payment(approval, transferReference, received, change, name, doc, email);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
