package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import co.lacava.gestion.support.IntegrationTest;

/** V21 es aditiva: crea las tablas de composición vacías y no cambia productos, recetas ni lotes existentes. */
class ComboMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "mig_combo";

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("V21 solo crea las tablas de composición de combos vacías y conserva productos y recetas existentes")
    void migrationIsAdditive() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("20").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            db.update("INSERT INTO " + SCHEMA + ".category (name) VALUES ('Combos')");
            db.update("INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at, tracks_stock) "
                    + "VALUES ('Combo uno', 1, 15000, now(), now(), false), ('Cerveza', 1, 9000, now(), now(), true)");
            db.update("INSERT INTO " + SCHEMA + ".recipe_line (product_id, ingredient_id, quantity) VALUES (1, 2, 3)");

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA + ".product", Long.class)).isEqualTo(2L);
            assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA + ".recipe_line", Long.class)).isEqualTo(1L);
            for (String table : List.of("combo_component", "combo_option_group", "combo_option")) {
                assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA + "." + table, Long.class)).isZero();
            }
            List<Map<String, Object>> rows = db.queryForList(
                    "SELECT name, tracks_stock FROM " + SCHEMA + ".product ORDER BY id");
            assertThat(rows).extracting(r -> r.get("tracks_stock")).containsExactly(false, true);
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    @Test
    @DisplayName("V21 las tablas impiden componentes repetidos, cantidad <= 0, auto-referencia y grupos repetidos")
    void tableConstraints() {
        long category = categoryId("Carta");
        jdbcTemplate.update("INSERT INTO product (name, category_id, price, created_at, updated_at, tracks_stock) "
                + "VALUES ('A', ?, 1, now(), now(), false), ('B', ?, 1, now(), now(), false)", category, category);
        jdbcTemplate.update("INSERT INTO combo_component (combo_id, component_id, quantity) VALUES (1, 2, 1)");
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO combo_component (combo_id, component_id, quantity) VALUES (1, 2, 1)"));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO combo_component (combo_id, component_id, quantity) VALUES (2, 1, 0)"));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO combo_component (combo_id, component_id, quantity) VALUES (1, 1, 1)"));
        jdbcTemplate.update("INSERT INTO combo_option_group (combo_id, name) VALUES (1, 'Bebida')");
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO combo_option_group (combo_id, name) VALUES (1, 'Bebida')"));
        jdbcTemplate.update("INSERT INTO combo_option (group_id, product_id) VALUES (1, 2)");
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO combo_option (group_id, product_id) VALUES (1, 2)"));
    }
}
