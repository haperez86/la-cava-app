package co.lacava.gestion.shared.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import co.lacava.gestion.menu.application.CategoryService;
import co.lacava.gestion.menu.application.ProductData;
import co.lacava.gestion.menu.application.ProductService;

/**
 * Carga única de la carta real (D66) en producción (HU-43, D68): si al arrancar con el perfil {@code prod} no hay
 * ningún producto, crea la categoría y los combos de {@code seed/carta.json}. No crea lotes ni existencias (el dueño
 * las registra en Inventario) ni usuarios, cuentas, pedidos o facturas. Con al menos un producto no hace nada, así no
 * pisa precios ni reactiva productos que el dueño cambió. Se desactiva con {@code MENU_SEED_ENABLED=false}.
 */
@Component
@Profile("prod")
public class MenuInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MenuInitializer.class);
    static final String PREFIX = "Carta inicial: ";

    private final ProductService products;
    private final CategoryService categories;
    private final TransactionTemplate transaction;
    private final boolean enabled;

    public MenuInitializer(ProductService products, CategoryService categories, PlatformTransactionManager txManager,
            @Value("${app.menu-seed.enabled:true}") boolean enabled) {
        this.products = products;
        this.categories = categories;
        this.transaction = new TransactionTemplate(txManager);
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        createIfNoProducts();
    }

    /** Crea la carta si la base no tiene productos y la carga está activa. Devuelve cuántos combos creó. */
    public int createIfNoProducts() {
        if (!enabled) {
            log.info("{}desactivada por MENU_SEED_ENABLED=false.", PREFIX);
            return 0;
        }
        if (products.hasProducts()) {
            return 0;
        }
        MenuSeedData menu = MenuSeedData.load();
        // Todo o nada: si falla uno, no queda una carta a medias que la próxima vez se daría por cargada.
        int created = transaction.execute(status -> {
            Long categoryId = categories.list().stream().filter(c -> c.name().equalsIgnoreCase(menu.category()))
                    .findFirst().map(CategoryService.CategoryView::id)
                    .orElseGet(() -> categories.create(menu.category()).id());
            for (MenuSeedData.Item item : menu.products()) {
                products.create(new ProductData(item.name(), categoryId, item.price(), item.description(),
                        item.icon(), item.minStock(), null, null, null, null, null,
                        null, true, false), null, 0L);
            }
            return menu.products().size();
        });
        log.info("{}creada la categoría {} con {} combos, sin existencias.", PREFIX, menu.category(), created);
        return created;
    }
}
