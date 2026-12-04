package co.lacava.gestion.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import co.lacava.gestion.billing.application.BillingService;
import co.lacava.gestion.billing.application.PayCommand;
import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.menu.application.CategoryService;
import co.lacava.gestion.menu.application.ProductData;
import co.lacava.gestion.menu.application.ProductService;
import co.lacava.gestion.menu.application.ProductState;
import co.lacava.gestion.menu.application.ProductView;
import co.lacava.gestion.orders.application.NewOrder;
import co.lacava.gestion.orders.application.OrderService;
import co.lacava.gestion.tables.application.TabView;
import co.lacava.gestion.tables.application.TableService;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.domain.Role;

/** P2: los datos de ejemplo solo se siembran contra una base en localhost. */
class LocalDataSeederTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "jdbc:postgresql://localhost:5432/lacava|true",
            "jdbc:postgresql://LOCALHOST/lacava|true",
            "jdbc:postgresql://127.0.0.1:5432/lacava|true",
            "jdbc:postgresql://[::1]:5432/lacava|true",
            "jdbc:postgresql:lacava|true",
            "jdbc:postgresql:///lacava|true",
            "jdbc:postgresql:///lacava?sslmode=disable|true",
            "jdbc:postgresql:lacava?PGHOST=db.example.com|false",
            "jdbc:postgresql://localhost/lacava?pghost=db.example.com|false",
            "jdbc:postgresql://db.example.com:5432/lacava|false",
            "jdbc:postgresql://10.0.0.5:5432/lacava|false",
            "jdbc:postgresql://localhost.example.com/lacava|false",
            "jdbc:postgresql://localhost:5432,db.example.com:5432/lacava|false",
            "jdbc:postgresql://exa mple/lacava|false",
            "postgresql://localhost/lacava|false",
            "no es una url|false" })
    @DisplayName("Solo localhost, 127.0.0.1, ::1 o una URL PostgreSQL sin host cuentan como base local")
    void detectsLocalDatabase(String url, boolean expected) {
        assertThat(LocalDataSeeder.isLocalDatabase(url)).isEqualTo(expected);
    }

    @Test
    @DisplayName("URL vacía o nula no es local")
    void emptyUrlIsNotLocal() {
        assertThat(LocalDataSeeder.isLocalDatabase(null)).isFalse();
        assertThat(LocalDataSeeder.isLocalDatabase("")).isFalse();
    }

    private final UserService users = mock(UserService.class);
    private final ProductService products = mock(ProductService.class);
    private final CategoryService categories = mock(CategoryService.class);
    private final InventoryService inventory = mock(InventoryService.class);
    private final TableService tables = mock(TableService.class);
    private final OrderService orders = mock(OrderService.class);
    private final CashService cash = mock(CashService.class);
    private final BillingService billing = mock(BillingService.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

    @Test
    @DisplayName("Con una base remota no siembra usuarios ni productos")
    void doesNotSeedRemoteDatabase() {
        seeder("jdbc:postgresql://db.example.com:5432/lacava").run(null);

        verifyNoInteractions(users, products, inventory, tables, orders, cash, billing);
    }

    @Test
    @DisplayName("HU-41 CA1 la carta del archivo tiene los 8 combos con nombre y precio exactos y respeta los límites de columna")
    void menuFileHasEightCombos() {
        MenuSeedData menu = MenuSeedData.load();

        assertThat(menu.category()).isEqualTo("Combos");
        assertThat(menu.products()).extracting(MenuSeedData.Item::name).containsExactly(
                "Copa de vino + Tabla mini de quesos y frutos secos",
                "Cerveza + Tapa española",
                "Bebida de temporada",
                "Sangría argentina + Mini choripán",
                "Cuba libre + Patacones con guacamole y pico de gallo",
                "Guaro tropical + Arepitas con chorizo en melao",
                "Vino caliente + Tabla mini de quesos y frutos secos",
                "Alternativa sin alcohol + Un bocado a tu elección");
        assertThat(menu.products()).extracting(i -> i.price().intValueExact())
                .containsExactly(15000, 15000, 15000, 15000, 15000, 15000, 15000, 13000);
        assertThat(menu.products()).allSatisfy(i -> {
            assertThat(i.name().length()).isLessThanOrEqualTo(60);
            assertThat(i.description().length()).isLessThanOrEqualTo(120);
        });
    }

    @Test
    @DisplayName("HU-41 CA2 en una base nueva crea la categoría Combos, los 8 combos sin control de existencias ni lote y no los productos de ejemplo")
    void seedsMenuCombos() {
        AppUser admin = mock(AppUser.class);
        when(admin.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.empty());
        when(users.findByUsername("admin")).thenReturn(Optional.empty(), Optional.of(admin));
        when(products.findByName(anyString())).thenReturn(Optional.empty());
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));
        when(categories.list()).thenReturn(java.util.List.of(), java.util.List.of(new CategoryService.CategoryView(3L, "Combos")));
        when(categories.create(anyString())).thenAnswer(inv -> new CategoryService.CategoryView(3L, inv.getArgument(0)));
        when(products.create(any(), any(), anyLong())).thenAnswer(inv -> view(((ProductData) inv.getArgument(0)).name()));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(txManager, times(8)).getTransaction(any());
        verify(users, times(4)).create(anyString(), anyString(), anyString(), any());
        verify(users, never()).create(anyString(), anyString(), anyString(), eq(Role.KITCHEN));
        verify(categories, times(1)).create("Combos");
        verify(products, times(8)).create(any(), any(), anyLong());
        verify(products).create(argThat(d -> d != null && d.name().equals("Cuba libre + Patacones con guacamole y pico de gallo")
                && d.price().compareTo(BigDecimal.valueOf(15000)) == 0), any(), eq(1L));
        verify(products).create(argThat(d -> d != null && d.name().startsWith("Alternativa sin alcohol")
                && d.price().compareTo(BigDecimal.valueOf(13000)) == 0), any(), eq(1L));
        verify(products, never()).create(argThat(d -> d != null && d.name().equals("Tabla La Cava")), any(), anyLong());
        // Los combos no controlan existencias: sin lote inicial y con tracksStock=false.
        verify(products, times(8)).create(argThat(d -> d != null && Boolean.FALSE.equals(d.tracksStock())), any(),
                anyLong());
        verify(inventory, never()).loadSampleLot(anyLong(), anyInt(), any(), any(), any(), anyLong());
        verify(tables, never()).create(anyInt());
    }

    @Test
    @DisplayName("HU-41 CA2 es idempotente: dos corridas no duplican combos ni lotes, y corre con productos preexistentes")
    void menuIsIdempotentAndRunsWithExistingProducts() {
        AppUser admin = mock(AppUser.class);
        when(admin.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(admin));
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));
        when(categories.list()).thenReturn(java.util.List.of(new CategoryService.CategoryView(3L, "Combos")));
        // Primera corrida: la base ya tiene los productos de ejemplo pero no los combos.
        when(products.findByName(anyString())).thenAnswer(inv -> {
            String n = inv.getArgument(0);
            return LocalDataSeeder.LEGACY_SAMPLE_PRODUCTS.contains(n) ? Optional.of(view(n)) : Optional.empty();
        });
        when(products.create(any(), any(), anyLong())).thenAnswer(inv -> view(((ProductData) inv.getArgument(0)).name()));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);
        verify(products, times(8)).create(any(), any(), anyLong());

        // Segunda corrida: los combos ya existen.
        when(products.findByName(anyString())).thenReturn(Optional.of(view("existente")));
        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(products, times(8)).create(any(), any(), anyLong());
        verify(inventory, never()).loadSampleLot(anyLong(), anyInt(), any(), any(), any(), anyLong());
        // La segunda corrida no vuelve a desactivar nada: solo las 11 de la primera.
        verify(products, times(11)).setActive(anyLong(), eq(false));
    }

    @Test
    @DisplayName("HU-41 CA3 con los 8 combos ya creados no vuelve a desactivar productos reactivados por el dueño")
    void doesNotReDeactivateWhenMenuAlreadySeeded() {
        AppUser admin = mock(AppUser.class);
        when(admin.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(admin));
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));
        when(products.findByName(anyString())).thenReturn(Optional.of(view("existente")));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(products, never()).create(any(), any(), anyLong());
        verify(products, never()).setActive(anyLong(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    @DisplayName("HU-41 CA3 desactiva sin borrar los 11 productos de ejemplo anteriores y deja los combos activos")
    void deactivatesLegacySamples() {
        AppUser admin = mock(AppUser.class);
        when(admin.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(admin));
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));
        when(categories.list()).thenReturn(java.util.List.of(new CategoryService.CategoryView(3L, "Combos")));
        when(products.findByName(anyString())).thenAnswer(inv -> {
            String n = inv.getArgument(0);
            return LocalDataSeeder.LEGACY_SAMPLE_PRODUCTS.contains(n) ? Optional.of(view(n)) : Optional.empty();
        });
        when(products.create(any(), any(), anyLong())).thenAnswer(inv -> view(((ProductData) inv.getArgument(0)).name()));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        assertThat(LocalDataSeeder.LEGACY_SAMPLE_PRODUCTS).hasSize(11);
        // Todos comparten el id 7 de view(): una desactivación por producto de ejemplo y ninguna activación.
        verify(products, times(11)).setActive(7L, false);
        verify(products, never()).setActive(anyLong(), eq(true));
    }

    @Test
    @DisplayName("HU-38 CA3 siembra 4 pedidos PENDING en cuentas de cliente con el servicio de pedidos si no hay ninguno")
    void seedsSampleOrders() {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(user));
        when(products.findByName(anyString())).thenReturn(Optional.of(view("existente")));
        when(tables.openTab(anyString())).thenReturn(tab(12L), tab(15L), tab(18L), tab(19L));
        when(orders.hasAny()).thenReturn(false);
        when(billing.hasAny()).thenReturn(true);
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(orders, times(4)).create(any(NewOrder.class), eq(1L), eq(Role.ADMIN));
        // HU-38: nunca se crean pedidos en mesas fijas; no se leen ni se crean mesas.
        verify(tables, never()).list();
        verify(tables, never()).create(anyInt());
        for (long tableId : new long[] { 12L, 15L, 18L, 19L }) {
            verify(orders).create(argThat(o -> o != null && o.tableId() == tableId && o.tableCode() == null),
                    eq(1L), eq(Role.ADMIN));
        }
    }

    @Test
    @DisplayName("HU-10 es idempotente: si ya hay pedidos no crea los de ejemplo")
    void doesNotDuplicateOrders() {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(user));
        when(products.findByName(anyString())).thenReturn(Optional.of(view("existente")));
        when(orders.hasAny()).thenReturn(true);
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(orders, never()).create(any(), anyLong(), any());
    }

    @Test
    @DisplayName("HU-18 siembra un turno abierto y cinco facturas del día (incluye Nequi y Daviplata) con el servicio de cobro en cuentas de cliente")
    void seedsOpenShiftAndFiveBills() {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(user));
        when(products.findByName(anyString())).thenReturn(Optional.of(view("existente")));
        when(tables.openTab(anyString())).thenReturn(tab(11L), tab(13L), tab(14L), tab(15L), tab(16L));
        when(orders.hasAny()).thenReturn(true);
        when(billing.hasAny()).thenReturn(false);
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(cash).open(eq(BigDecimal.valueOf(200000)), eq(1L));
        verify(orders, times(5)).create(any(NewOrder.class), eq(1L), eq(Role.ADMIN));
        for (long tableId : new long[] { 11L, 13L, 14L, 15L, 16L }) {
            verify(billing).pay(eq(tableId), any(PayCommand.class), eq(1L));
        }
        verify(billing).pay(eq(13L), argThat(c -> c.paymentMethod() == PaymentMethod.CARD
                && "845921".equals(c.approvalCode())), eq(1L));
        verify(billing).pay(eq(15L), argThat(c -> c.paymentMethod() == PaymentMethod.NEQUI
                && "NQ-20261128-0112".equals(c.transferReference())), eq(1L));
        verify(billing).pay(eq(16L), argThat(c -> c.paymentMethod() == PaymentMethod.DAVIPLATA
                && "DV-20261128-0387".equals(c.transferReference())), eq(1L));
    }

    @Test
    @DisplayName("HU-18 es idempotente: si ya hay facturas no abre turno ni cobra")
    void doesNotDuplicateBills() {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(1L);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(user));
        when(products.findByName(anyString())).thenReturn(Optional.of(view("existente")));
        when(orders.hasAny()).thenReturn(true);
        when(billing.hasAny()).thenReturn(true);
        when(inventory.today()).thenReturn(LocalDate.of(2026, 11, 27));

        seeder("jdbc:postgresql://localhost:5432/lacava").run(null);

        verify(cash, never()).open(any(), anyLong());
        verify(billing, never()).pay(anyLong(), any(), anyLong());
    }

    private LocalDataSeeder seeder(String url) {
        return new LocalDataSeeder(users, products, categories, inventory, tables, orders, cash, billing, ZoneId.of("America/Bogota"),
                new TransactionTemplate(txManager), url);
    }

    private static ProductView view(String name) {
        return new ProductView(7L, name, 1L, "Tablas", BigDecimal.TEN, null, null, 0, true, null, null, 0,
                ProductState.OUT_OF_STOCK, false, "Agotado");
    }

    private static TabView tab(long id) {
        return new TabView(id, "Cliente", id, 0, BigDecimal.ZERO, null, null);
    }
}
