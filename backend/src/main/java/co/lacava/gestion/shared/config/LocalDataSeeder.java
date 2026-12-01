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

    private static final int SAMPLE_LOT_DAYS = 365;
    /** Productos de ejemplo que sembraba la versión anterior (demo/index.html); HU-41 los desactiva. */
    static final List<String> LEGACY_SAMPLE_PRODUCTS = List.of("Tabla La Cava", "Tabla para dos", "Copa de vino tinto",
            "Vino botella", "Cóctel de frutos rojos", "Limonada natural", "Agua", "Postre de la casa", "Tabla vegetariana",
            "Vino caliente navideño", "Sangría de verano");

    private final MenuSeedData menu = MenuSeedData.load();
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
        // Solo la primera vez por base: si el dueño reactiva un producto de ejemplo, no se vuelve a desactivar.
        if (seedMenu() > 0) {
            deactivateLegacySamples();
        }
        seedOrders();
        seedBills();
    }

    /**
     * Turno de caja abierto y cinco facturas del día (docs/02, D47), creadas con {@link OrderService} y
     * {@link BillingService#pay} como un cobro real (efectivo, datáfono, transferencia, Nequi y Daviplata) en cuentas de cliente (HU-38).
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
                    combo(0, 1), combo(1, 2));
            seedBill("Sofía Ramírez", "andres", cashierId, adminId,
                    new PayCommand(PaymentMethod.CARD, null, "845921", null, null, null, null),
                    combo(3, 2), combo(7, 1));
            seedBill("Restaurante Los Andes", "laura", cashierId, adminId,
                    new PayCommand(PaymentMethod.TRANSFER, null, null, "TRF-20261128-0457",
                            "Restaurante Los Andes", "900123456-7", "compras@losandes.co"),
                    combo(4, 3), combo(5, 1));
            // S1: Nequi y Daviplata son medios propios, con la referencia del pago.
            seedBill("Camilo Díaz", "andres", cashierId, adminId,
                    new PayCommand(PaymentMethod.NEQUI, null, null, "NQ-20261128-0112", null, null, null),
                    combo(2, 1));
            seedBill("Valentina Ortiz", "laura", cashierId, adminId,
                    new PayCommand(PaymentMethod.DAVIPLATA, null, null, "DV-20261128-0387", null, null, null),
                    combo(6, 1));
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
                combo(1, 1), combo(0, 1));
        seedOrder(openTab("Sofía Ramírez"), "laura", null, adminId,
                item(menu.products().get(0).name(), 1, "Sin hielo"), combo(6, 2));
        seedOrder(openTab("Mateo Cruz"), "andres", "Cumpleaños: el postre con vela", adminId,
                item(menu.products().get(2).name(), 2, "Poca azúcar"), combo(3, 1));
        seedOrder(openTab("Valentina Ortiz"), "laura", null, adminId,
                combo(4, 1), combo(7, 2));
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

    /**
     * Carta real (D66, HU-41): crea la categoría y los combos de {@code seed/carta.json} que falten (por nombre) con un
     * lote inicial de vencimiento lejano. Corre aunque la base ya tenga productos; devuelve cuántos combos creó.
     */
    private int seedMenu() {
        int created = 0;
        long adminId = users.findByUsername("admin").map(AppUser::getId).orElseThrow();
        for (MenuSeedData.Item item : menu.products()) {
            if (products.findByName(item.name()).isPresent()) {
                continue;
            }
            created++;
            // Producto y lote en una sola transacción: si el lote falla, no queda un producto a medias que la
            // idempotencia (por nombre) daría por sembrado.
            transaction.executeWithoutResult(status -> {
                ProductView product = products.create(new ProductData(item.name(), categoryId(menu.category()),
                        item.price(), item.description(), item.icon(), item.minStock(), null, null), null, adminId);
                LocalDate today = inventory.today();
                if (item.initialStock() > 0) {
                    inventory.loadSampleLot(product.id(), item.initialStock(), today.plusDays(SAMPLE_LOT_DAYS), null,
                            today.minusDays(2).atStartOfDay(businessZone).toInstant(), adminId);
                }
            });
        }
        return created;
    }

    /** Desactiva (sin borrar) los productos de ejemplo anteriores, por los nombres que sembraba este seeder. */
    private void deactivateLegacySamples() {
        for (String name : LEGACY_SAMPLE_PRODUCTS) {
            products.findByName(name).filter(ProductView::active).ifPresent(p -> products.setActive(p.id(), false));
        }
    }

    private NewOrder.Item combo(int index, int quantity) {
        return item(menu.products().get(index).name(), quantity, null);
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
     * fijado por la propiedad {@code PGHOST}). Las URL PostgreSQL sin host ({@code jdbc:postgresql:lacava},
     * {@code jdbc:postgresql:///lacava}) las resuelve el driver a {@code localhost}.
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
