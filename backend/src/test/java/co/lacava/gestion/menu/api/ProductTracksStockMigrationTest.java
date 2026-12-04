package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import co.lacava.gestion.support.IntegrationTest;

/** V18 es aditiva: todo producto existente (también los de "Combos") queda con tracks_stock=true y nada más cambia. */
class ProductTracksStockMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "mig_tracks_stock";

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("V18 deja tracks_stock=true en todos los productos existentes, incluidos los Combos, sin tocar filas ni lotes")
    void migrationKeepsEveryProductTracked() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("17").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            db.update("INSERT INTO " + SCHEMA + ".app_user (username, full_name, password_hash, role, created_at) "
                    + "VALUES ('admin', 'Administrador', 'x', 'ADMIN', now())");
            db.update("INSERT INTO " + SCHEMA + ".category (name) VALUES ('Combos'), ('Bebidas')");
            db.update("INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at) "
                    + "VALUES ('Combo uno', 1, 15000, now(), now()), ('Combo dos', 1, 20000, now(), now()), "
                    + "('Cerveza', 2, 9000, now(), now())");
            db.update("INSERT INTO " + SCHEMA + ".stock_lot (product_id, quantity_received, quantity_available, "
                    + "expires_on, received_at, created_by) VALUES (3, 10, 10, '2030-01-01', now(), 1)");

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            List<Map<String, Object>> rows = db.queryForList(
                    "SELECT name, price, tracks_stock FROM " + SCHEMA + ".product ORDER BY id");
            assertThat(rows).extracting(r -> r.get("name")).containsExactly("Combo uno", "Combo dos", "Cerveza");
            assertThat(rows).extracting(r -> r.get("tracks_stock")).containsOnly(true);
            assertThat(rows).hasSize(3);
            assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA + ".stock_lot", Long.class)).isEqualTo(1L);
            assertThat(db.queryForObject("SELECT quantity_available FROM " + SCHEMA + ".stock_lot", Integer.class))
                    .isEqualTo(10);
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }
}
