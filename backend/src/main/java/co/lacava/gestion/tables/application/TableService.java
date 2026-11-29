package co.lacava.gestion.tables.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.orders.application.OrderChanged;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.Problems;
import co.lacava.gestion.shared.security.AttemptLimiter;
import co.lacava.gestion.tables.domain.DiningTable;
import co.lacava.gestion.tables.domain.TableKind;
import co.lacava.gestion.tables.infrastructure.DiningTableRepository;

/** Mesas y sus códigos QR (LCV-HU-07, D35). */
@Service
public class TableService {

    public static final String DUPLICATE_NUMBER = "Ya existe una mesa con ese número.";
    public static final String NOT_FOUND = "La mesa no existe.";
    /** Mismo mensaje para código mal formado, token que no coincide, PIN errado y mesa inexistente o inactiva. */
    public static final String INVALID_CODE = "Código de mesa inválido";

    private final DiningTableRepository tables;
    private final TableTokenService tokens;
    private final Clock clock;
    private final PinAttemptService pinAttempts;
    private final TablePassService passes;
    private final OpenTableOrders openOrders;
    private final ApplicationEventPublisher events;

    public TableService(DiningTableRepository tables, TableTokenService tokens, Clock clock,
            PinAttemptService pinAttempts, TablePassService passes, OpenTableOrders openOrders,
            ApplicationEventPublisher events) {
        this.events = events;
        this.tables = tables;
        this.tokens = tokens;
        this.clock = clock;
        this.pinAttempts = pinAttempts;
        this.passes = passes;
        this.openOrders = openOrders;
    }

    /** LCV-HU-09 CA1: mesas por número con estado, etapa, pedidos abiertos, total y último mesero (sin N+1). */
    @Transactional(readOnly = true)
    public List<TableView> list() {
        Map<Long, TableOccupancy> occupancy = openOrders.occupancyByTable();
        return tables.findByKindOrderByNumberAsc(TableKind.TABLE).stream()
                .map(t -> TableView.of(t.getId(), t.displayNumber(), t.isActive(), occupancy.get(t.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean existsByNumber(int number) {
        return tables.existsByNumber(number);
    }

    public static final String CUSTOMER_REQUIRED = "El nombre del cliente es obligatorio.";
    public static final String CUSTOMER_TOO_LONG = "El nombre del cliente no puede superar los 80 caracteres.";
    public static final int CUSTOMER_NAME_MAX = 80;

    /** HU-35 CA2: abre una cuenta de cliente sin QR con el siguiente ticket; nombre recortado, 1 a 80 (422 en el campo). */
    @Transactional
    public TabView openTab(String customerName) {
        String name = customerName == null ? "" : customerName.trim();
        if (name.isEmpty()) {
            throw invalidName(CUSTOMER_REQUIRED);
        }
        if (name.length() > CUSTOMER_NAME_MAX) {
            throw invalidName(CUSTOMER_TOO_LONG);
        }
        DiningTable saved = tables.save(DiningTable.tab(name, tables.nextTicketNumber(), clock.instant()));
        // HU-38: las pantallas de Cuentas y Caja de los demás se refrescan con el mismo `order-changed` (sin pedido ni
        // estado: solo `tableId`); llega a los conectados únicamente si la transacción se confirma.
        events.publishEvent(new OrderChanged(null, saved.getId(), null));
        return new TabView(saved.getId(), saved.getCustomerName(), saved.getTicketNumber(), 0, BigDecimal.ZERO, null,
                null);
    }

    /** HU-35 CA4: cuentas de cliente sin cobrar, por ticket, con el resumen de sus pedidos abiertos. */
    @Transactional(readOnly = true)
    public List<TabView> openTabs() {
        Map<Long, TableOccupancy> occupancy = openOrders.occupancyByTable();
        return tables.findByKindAndClosedAtIsNullOrderByTicketNumberAsc(TableKind.TAB).stream().map(t -> {
            TableOccupancy o = occupancy.get(t.getId());
            return o == null
                    ? new TabView(t.getId(), t.getCustomerName(), t.getTicketNumber(), 0, BigDecimal.ZERO, null, null)
                    : new TabView(t.getId(), t.getCustomerName(), t.getTicketNumber(), o.openOrders(), o.total(),
                            o.stage(), o.waiterName());
        }).toList();
    }

    /** CA1: alta con token HMAC y PIN de 4 dígitos. */
    @Transactional
    public TableView create(int number) {
        if (tables.existsByNumber(number)) {
            throw BusinessException.conflict(DUPLICATE_NUMBER);
        }
        DiningTable table = new DiningTable(number, tokens.newToken(number), tokens.newPin(), clock.instant());
        DiningTable saved = tables.save(table);
        return TableView.of(saved.getId(), saved.getNumber(), saved.isActive(), null);
    }

    /** CA1: activa o desactiva la mesa. */
    @Transactional
    public TableView setActive(long id, boolean active) {
        DiningTable table = findTable(id);
        table.setActive(active);
        return view(table);
    }

    /** CA3: nuevo token (nuevo nonce) y nuevo PIN; el QR y el PIN anteriores dejan de servir. */
    @Transactional
    public TableView rotateToken(long id) {
        DiningTable table = findTable(id);
        table.rotate(tokens.newToken(table.getNumber()), tokens.newPin(), clock.instant());
        return view(table);
    }

    /** CA2: datos de la hoja de QR, solo mesas activas, ordenadas por número. */
    @Transactional(readOnly = true)
    public List<QrSheetEntry> qrSheet() {
        return tables.findByKindAndActiveTrueOrderByNumberAsc(TableKind.TABLE).stream()
                .map(t -> new QrSheetEntry(t.getNumber(), tokens.code(t.getNumber(), t.getQrToken()), t.getPin()))
                .toList();
    }

    /**
     * Mesa activa cuyo código del QR coincide (comparación en tiempo constante), o 404 genérico. Devuelve la cuenta
     * abierta y un comprobante de mesa (D37) emitido para {@code userId}.
     */
    @Transactional(readOnly = true)
    public ResolvedTable resolveByCode(String code, long userId) {
        DiningTable table = tokens.parse(code)
                .flatMap(parsed -> activeByNumber(parsed.number())
                        .filter(t -> tokens.matches(t.getQrToken(), parsed.token())))
                .orElseThrow(TableService::invalidCode);
        return resolved(table, userId);
    }

    /**
     * Respaldo manual: número de mesa y PIN (comparación en tiempo constante), o 404 genérico. Limitado por usuario
     * (D36): el intento se reserva antes de comparar; durante el bloqueo responde el mismo 404 aunque el PIN sea
     * correcto. Siempre se busca y compara, para que el bloqueo no se distinga por el tiempo de respuesta.
     */
    @Transactional(readOnly = true)
    public ResolvedTable resolveByPin(int number, String pin, long userId, String username) {
        AttemptLimiter.Permit permit = pinAttempts.tryAcquire(userId);
        Optional<DiningTable> table = activeByNumber(number).filter(t -> tokens.matches(t.getPin(), pin));
        if (!permit.allowed()) {
            throw invalidCode();
        }
        if (table.isEmpty()) {
            pinAttempts.recordFailure(permit, userId, username, number);
            throw invalidCode();
        }
        pinAttempts.recordSuccess(userId);
        return resolved(table.get(), userId);
    }

    @Transactional(readOnly = true)
    public TableAccount account(long id) {
        return account(find(id));
    }

    /**
     * LCV-HU-40 CA2: cuenta de una cuenta de cliente abierta para el mesero (solo lectura). Una mesa fija responde 403:
     * el mesero solo entra a las cuentas de cliente que ya lista {@code GET /tables/tabs}.
     */
    @Transactional(readOnly = true)
    public TableAccount tabAccount(long id) {
        DiningTable table = find(id);
        if (!table.isTab()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, Problems.FORBIDDEN);
        }
        return account(table);
    }

    private Optional<DiningTable> activeByNumber(int number) {
        return tables.findByNumber(number).filter(DiningTable::isActive);
    }

    /** Mesa fija (no cuenta de cliente): activar y regenerar QR no aplican a las cuentas de cliente. */
    private DiningTable findTable(long id) {
        return tables.findById(id).filter(t -> !t.isTab()).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
    }

    private DiningTable find(long id) {
        return tables.findById(id).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
    }

    private TableAccount account(DiningTable table) {
        return new TableAccount(table.getId(), table.displayNumber(), openOrders.openAccount(table.getId()));
    }

    private ResolvedTable resolved(DiningTable table, long userId) {
        TablePassService.TablePass pass = passes.issue(table, userId);
        return new ResolvedTable(table.getId(), table.displayNumber(), openOrders.openAccount(table.getId()),
                pass.value(), pass.expiresAt());
    }

    private TableView view(DiningTable table) {
        return TableView.of(table.getId(), table.getNumber(), table.isActive(),
                openOrders.occupancyByTable().get(table.getId()));
    }

/** 422 con el error en el campo {@code customerName}, como las validaciones del cobro. */    private static BusinessException invalidName(String message) {        return new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT, Problems.VALIDATION,                Map.of("errors", List.of(new FieldError("customerName", message))));    }
    private static BusinessException invalidCode() {
        return BusinessException.notFound(INVALID_CODE);
    }
}
