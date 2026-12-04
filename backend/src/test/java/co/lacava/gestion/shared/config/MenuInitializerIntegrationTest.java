package co.lacava.gestion.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import co.lacava.gestion.menu.application.CategoryService;
import co.lacava.gestion.menu.application.ProductData;
import co.lacava.gestion.menu.application.ProductService;
import co.lacava.gestion.menu.application.ProductView;
import co.lacava.gestion.support.IntegrationTest;

/** LCV-HU-43 (D68): carga única de la carta en producción. */
class MenuInitializerIntegrationTest extends IntegrationTest {

    @Autowired
    private ProductService products;

    @Autowired
    private CategoryService categories;

    @Autowired
    private PlatformTransactionManager txManager;

    @Autowired
    private JdbcTemplate jdbc;

    private MenuInitializer initializer(boolean enabled) {
        return new MenuInitializer(products, categories, txManager, enabled);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    @Test
    @DisplayName("CA1 CA2 base sin productos: crea Combos y los 8 combos con datos exactos y sin lotes ni otros datos")
    void emptyDatabaseCreatesTheMenuWithoutStock() {
        int created = initializer(true).createIfNoProducts();

        MenuSeedData menu = MenuSeedData.load();
        assertThat(created).isEqualTo(8);
        assertThat(categories.list()).extracting(CategoryService.CategoryView::name).containsExactly("Combos");
        assertThat(count("product")).isEqualTo(8);
        for (MenuSeedData.Item item : menu.products()) {
            ProductView p = products.findByName(item.name()).orElseThrow();
            assertThat(p.price()).isEqualByComparingTo(item.price());
            assertThat(p.description()).isEqualTo(item.description());
            assertThat(p.icon()).isEqualTo(item.icon());
            assertThat(p.minStock()).isEqualTo(item.minStock());
            assertThat(p.active()).isTrue();
            assertThat(p.tracksStock()).isFalse();
        }
        assertThat(count("stock_lot")).isZero();
        assertThat(count("stock_movement")).isZero();
        assertThat(count("app_user")).isZero();
        assertThat(count("customer_order")).isZero();
        assertThat(count("bill")).isZero();
    }

    @Test
    @DisplayName("CA3 con al menos un producto no hace nada (ni pisa precios ni reactiva) y es idempotente")
    void existingProductsCreateNothing() {
        Long categoryId = categories.create("Bebidas").id();
        ProductView mine = products.create(new ProductData("Mi producto", categoryId, new BigDecimal("9000"), null,
                null, 0, null, null), null, 1L);
        products.setActive(mine.id(), false);

        assertThat(initializer(true).createIfNoProducts()).isZero();

        assertThat(count("product")).isEqualTo(1);
        assertThat(categories.list()).extracting(CategoryService.CategoryView::name).containsExactly("Bebidas");
        assertThat(products.get(mine.id()).active()).isFalse();

        jdbc.execute("TRUNCATE TABLE product, category RESTART IDENTITY CASCADE");
        initializer(true).createIfNoProducts();
        long first = count("product");
        assertThat(initializer(true).createIfNoProducts()).isZero();
        assertThat(count("product")).isEqualTo(first).isEqualTo(8);
    }

    @Test
    @DisplayName("CA4 con MENU_SEED_ENABLED=false no hace nada")
    void disabledCreatesNothing() {
        assertThat(initializer(false).createIfNoProducts()).isZero();

        assertThat(count("product")).isZero();
        assertThat(categories.list()).isEmpty();
    }

    @Test
    @DisplayName("CA4 el valor por defecto de app.menu-seed.enabled es true y application-prod.yml lo documenta")
    void propertyDefaultsToEnabled() throws Exception {
        String yml = new String(new org.springframework.core.io.ClassPathResource("application-prod.yml")
                .getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(yml).contains("MENU_SEED_ENABLED:true");
    }

    @Test
    @DisplayName("CA1 CA5 el inicializador solo existe con el perfil prod (local conserva LocalDataSeeder)")
    void onlyActiveInProd() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withBean(ProductService.class, () -> mock(ProductService.class))
                .withBean(CategoryService.class, () -> mock(CategoryService.class))
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withUserConfiguration(MenuInitializer.class);

        runner.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasSingleBean(MenuInitializer.class));
        runner.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local"))
                .run(ctx -> assertThat(ctx).doesNotHaveBean(MenuInitializer.class));
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(MenuInitializer.class));
    }
}
