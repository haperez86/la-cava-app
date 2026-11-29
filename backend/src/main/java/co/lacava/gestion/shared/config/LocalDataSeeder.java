package co.lacava.gestion.shared.config;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import co.lacava.gestion.billing.application.BillingService;
import co.lacava.gestion.billing.application.PayCommand;
import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.menu.application.CategoryService;
import co.lacava.gestion.menu.application.ProductData;
import co.lacava.gestion.menu.application.ProductService;
import co.lacava.gestion.menu.application.ProductView;
import co.lacava.gestion.orders.application.NewOrder;
import co.lacava.gestion.orders.application.OrderService;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.InvalidFieldsException;
import co.lacava.gestion.tables.application.TabView;
import co.lacava.gestion.tables.application.TableService;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.domain.Role;

/**
 * Datos de ejemplo del perfil {@code local}: usuarios de la demo con contraseña {@code <usuario>123} y productos de la
 * carta con lotes de fechas relativas al {@code Clock} (incluido uno vencido). Idempotente: un producto que ya existe
 * (por nombre) no se vuelve a crear ni recibe lotes. No crea mesas fijas ni usuarios de Preparación (HU-38, D64 y D65) y,
 * si aún no hay ningún pedido, unos pedidos {@code PENDING} en cuentas de cliente creados con {@link OrderService}
 * (consumen lotes en FEFO como un pedido real).
 * Solo siembra si la base de datos está en esta máquina (P2): las claves son predecibles.
 */
@Component
@Profile("local")
class LocalDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalDataSeeder.class);
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");
    private static final String POSTGRES_PREFIX = "jdbc:postgresql:";

    private final UserService users;
    private final ProductService products;
    private final CategoryService categories;
    private final InventoryService inventory;
    private final TableService tables;
    private final OrderService orders;
    private final CashService cash;
    private final BillingService billing;
    private final ZoneId businessZone;
    private final TransactionTemplate transaction;
    private final String datasourceUrl;

    LocalDataSeeder(UserService users, ProductService products, CategoryService categories,
            InventoryService inventory, TableService tables,
            OrderService orders, CashService cash, BillingService billing, ZoneId businessZone,
            TransactionTemplate transaction, @Value("${spring.datasource.url:}") String datasourceUrl) {
        this.users = users;
        this.products = products;
        this.categories = categories;
        this.inventory = inventory;
        this.tables = tables;
        this.orders = orders;
        this.cash = cash;
        this.billing = billing;
        this.businessZone = businessZone;
        this.transaction = transaction;
        this.datasourceUrl = datasourceUrl;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!isLocalDatabase(datasourceUrl)) {
            log.warn("No se cargan los datos de ejemplo: la base de datos no está en localhost (host: {}). "
                    + "Los usuarios de ejemplo tienen claves predecibles.", hostOf(datasourceUrl));
            return;
        }
        seedUser("admin", "Administrador Demo", Role.ADMIN);
        seedUser("camila", "Camila Torres", Role.CASHIER);
        seedUser("laura", "Laura Gómez", Role.WAITER);
        seedUser("andres", "Andrés Rojas", Role.WAITER);
        seedProducts();
        seedOrders();
        seedBills();
    }

    /**
     * Turno de caja abierto y tres facturas del día (docs/02, D47), creadas con {@link OrderService} y
     * {@link BillingService#pay} como un cobro real (efectivo, datáfono y transferencia) en cuentas de cliente (HU-38).
     * Solo si aún no hay ninguna factura; si ya hay un turno abierto lo reutiliza.
     */
    private void seedBills() {
        if (billing.hasAny()) {
            return;
        }
        Long adminId = users.findByUsername("admin").map(AppUser::getId).orElse(null);
        Long cashierId = users.findByUsername("camila").map(AppUser::getId).orElse(null);
        if (adminId == null || cashierId == null) {
            return;
        }
        try {
            if (cash.current().isEmpty()) {
                cash.open(BigDecimal.valueOf(200000), adminId);
            }
            seedBill("Ana Pérez", "laura", cashierId, adminId,
                    new PayCommand(PaymentMethod.CASH, BigDecimal.valueOf(100000), null, null, "Ana Pérez",
                            "1032456789", null),
                    item("Tabla La Cava", 1, null), item("Copa de vino tinto", 2, null));
            seedBill("Sofía Ramírez", "andres", cashierId, adminId,
                    new PayCommand(PaymentMethod.CARD, null, "845921", null, null, null, null),
                    item("Cóctel de frutos rojos", 2, null), item("Agua", 1, null));
            seedBill("Restaurante Los Andes", "laura", cashierId, adminId,
                    new PayCommand(PaymentMethod.TRANSFER, null, null, "TRF-20261128-0457",
                            "Restaurante Los Andes", "900123456-7", "compras@losandes.co"),
                    item("Vino botella", 1, null), item("Postre de la casa", 2, null));
        } catch (BusinessException | InvalidFieldsException e) {
            // Los datos de ejemplo nunca deben impedir el arranque local.
            log.warn("No se crean las facturas de ejemplo: {}", e.getMessage());
        }
    }

    private void seedBill(String customer, String waiter, long cashierId, long adminId, PayCommand payment,
            NewOrder.Item... lines) {
        Long waiterId = users.findByUsername(waiter).map(AppUser::getId).orElse(null);
        if (waiterId == null || Arrays.asList(lines).contains(null)) {
            log.warn("No se crea una factura de ejemplo: falta el mesero o un producto.");
            return;
        }
        TabView tab = tables.openTab(customer);
        if (tab == null) {
            return;
        }
        orders.create(new NewOrder(tab.id(), waiterId, List.of(lines), null, null), adminId, Role.ADMIN);
        billing.pay(tab.id(), payment, cashierId);
    }

    /**
     * Pedidos {@code PENDING} de ejemplo (docs/02): los registra el administrador asignando a Laura o Andrés, como haría
     * el cajero. Solo si no hay ningún pedido; un pedido que ya no alcanza (lotes consumidos) se omite con un aviso.
     */
    private void seedOrders() {
        if (orders.hasAny()) {
            return;
        }
        long adminId = users.findByUsername("admin").map(AppUser::getId).orElseThrow();
        // HU-38: los pedidos de ejemplo viven en cuentas de cliente (sin mesas fijas ni QR).
        seedOrder(openTab("Carlos Mejía"), "andres", null, adminId,
                item("Limonada natural", 1, null), item("Tabla La Cava", 1, null));
        seedOrder(openTab("Sofía Ramírez"), "laura", null, adminId,
                item("Tabla La Cava", 1, "Sin aceitunas"), item("Copa de vino tinto", 2, null));
        seedOrder(openTab("Mateo Cruz"), "andres", "Cumpleaños: el postre con vela", adminId,
                item("Limonada natural", 2, "Poca azúcar"), item("Postre de la casa", 1, null));
        seedOrder(openTab("Valentina Ortiz"), "laura", null, adminId,
                item("Vino botella", 1, null), item("Agua", 2, null));
    }

    private Long openTab(String customer) {
        TabView tab = tables.openTab(customer);
        return tab == null ? null : tab.id();
    }

    private void seedOrder(Long tableId, String waiter, String note, long adminId, NewOrder.Item... lines) {
        Long waiterId = users.findByUsername(waiter).map(AppUser::getId).orElse(null);
        if (tableId == null || waiterId == null || Arrays.asList(lines).contains(null)) {
            log.warn("No se crea un pedido de ejemplo: falta la mesa, el mesero o un producto.");
            return;
        }
        try {
            orders.create(new NewOrder(tableId, waiterId, List.of(lines), note, null), adminId, Role.ADMIN);
        } catch (BusinessException | InvalidFieldsException e) {
            // Un pedido de ejemplo que no se puede crear nunca debe impedir el arranque local.
            log.warn("No se crea un pedido de ejemplo: {}", e.getMessage());
        }
    }

    private NewOrder.Item item(String productName, int quantity, String note) {
        return products.findByName(productName)
                .map(p -> new NewOrder.Item(p.id(), quantity, note))
                .orElse(null);
    }

    /** Productos de la demo (demo/index.html y docs/02, "Datos de ejemplo"). Lotes: {cantidad, días desde hoy}. */
    private void seedProducts() {
        long adminId = users.findByUsername("admin").map(AppUser::getId).orElseThrow();
        LocalDate today = inventory.today();
        seedProduct("Tabla La Cava", "Tablas", 58000, "🧀", "Selección de quesos y charcutería", 4, null, null,
                List.of(new int[] { 9, 3 }), adminId);
        seedProduct("Tabla para dos", "Tablas", 42000, "🥖", "Para compartir", 4, null, null,
                List.of(new int[] { 7, 4 }), adminId);
        seedProduct("Copa de vino tinto", "Vinos", 18000, "🍷", "Copa de la casa", 10, null, null,
                List.of(new int[] { 36, 240 }), adminId);
        seedProduct("Vino botella", "Vinos", 95000, "🍾", "Selección de la casa", 3, null, null,
                List.of(new int[] { 8, 400 }), adminId);
        seedProduct("Cóctel de frutos rojos", "Cócteles", 26000, "🍹", "Preparación de la casa", 5, null, null,
                List.of(new int[] { 14, 2 }), adminId);
        seedProduct("Limonada natural", "Bebidas", 12000, "🍋", "Natural y refrescante", 5, null, null,
                List.of(new int[] { 12, 1 }), adminId);
        seedProduct("Agua", "Bebidas", 6000, "💧", "Agua personal", 10, null, null,
                List.of(new int[] { 30, 180 }), adminId);
        seedProduct("Postre de la casa", "Postres", 16000, "🍰", "Porción individual", 4, null, null,
                List.of(new int[] { 2, -1 }, new int[] { 3, 1 }), adminId);
        seedProduct("Tabla vegetariana", "Tablas", 45000, "🥗", "Quesos, frutas y frutos secos", 3, null, null,
                List.of(), adminId);
        seedProduct("Vino caliente navideño", "Vinos", 22000, "🎄", "Especial de temporada", 5, "Navidad",
                LocalDate.of(today.getYear(), 12, 31), List.of(new int[] { 15, 20 }), adminId);
        seedProduct("Sangría de verano", "Cócteles", 24000, "🍊", "Especial de temporada", 5, "Verano",
                today.minusDays(10), List.of(new int[] { 6, 30 }), adminId);
    }

    private void seedProduct(String name, String category, int price, String icon, String description, int minStock,
            String seasonName, LocalDate seasonUntil, List<int[]> lots, long adminId) {
        if (products.findByName(name).isPresent()) {
            return;
        }
        // Producto y lotes en una sola transacción: si un lote falla, no queda un producto a medias que la
        // idempotencia (por nombre) daría por sembrado.
        transaction.executeWithoutResult(status -> {
            ProductView product = products.create(new ProductData(name, categoryId(category), BigDecimal.valueOf(price),
                    description, icon, minStock, seasonName, seasonUntil), null, adminId);
            LocalDate today = inventory.today();
            for (int[] lot : lots) {
                inventory.loadSampleLot(product.id(), lot[0], today.plusDays(lot[1]), null,
                        today.minusDays(2).atStartOfDay(businessZone).toInstant(), adminId);
            }
        });
    }

    /** Id de la categoría con ese nombre (sin distinguir mayúsculas); la crea si no existe (idempotente). */
    private Long categoryId(String name) {
        return categories.list().stream().filter(c -> c.name().equalsIgnoreCase(name)).findFirst()
                .map(CategoryService.CategoryView::id)
                .orElseGet(() -> categories.create(name).id());
    }

    /** {@code true} solo si la URL JDBC apunta a {@code localhost}, {@code 127.0.0.1} o {@code ::1}. */
    static boolean isLocalDatabase(String jdbcUrl) {
        String host = hostOf(jdbcUrl);
        return host != null && LOCAL_HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    /**
     * Host de una URL {@code jdbc:...}, o {@code null} si no se puede extraer (URL malformada, varios hosts o host
     * fijado por la propiedad {@code PGHOST}). Las URL PostgreSQL sin host ({@code jdbc:postgresql:la_cava},
     * {@code jdbc:postgresql:///la_cava}) las resuelve el driver a {@code localhost}.
     */
    static String hostOf(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:")) {
            return null;
        }
        if (jdbcUrl.toLowerCase(Locale.ROOT).contains("pghost=")) {
            return null;
        }
        if (jdbcUrl.startsWith(POSTGRES_PREFIX)) {
            String rest = jdbcUrl.substring(POSTGRES_PREFIX.length());
            if (!rest.startsWith("//") || rest.startsWith("///")) {
                return "localhost";
            }
        }
        try {
            return URI.create(jdbcUrl.substring("jdbc:".length())).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void seedUser(String username, String fullName, Role role) {
        if (users.findByUsername(username).isEmpty()) {
            users.create(username, fullName, username + "123", role);
        }
    }
}
