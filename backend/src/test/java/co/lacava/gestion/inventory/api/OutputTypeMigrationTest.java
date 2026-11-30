package co.lacava.gestion.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

/** LCV-HU-25 CA3: la migración V9 crea la tabla con los tipos actuales y conserva los movimientos existentes. */
class OutputTypeMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "mig_hu25";

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("CA3 la migración siembra los 4 tipos y completa output_type_id de los históricos sin cambiar su type")
    void ca3MigrationSeedsTypesAndKeepsHistoricMovements() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("8").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            db.update("INSERT INTO " + SCHEMA + ".app_user (username, full_name, password_hash, role, created_at) "
                    + "VALUES ('admin', 'Administrador', 'x', 'ADMIN', now())");
            db.update("INSERT INTO " + SCHEMA + ".category (name) VALUES ('Vinos')");
            db.update("INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at) "
                    + "VALUES ('Copa', 1, 100, now(), now())");
            for (String type : List.of("LOT_IN", "WASTE_OUT", "DAMAGED_OUT", "INTERNAL_USE_OUT", "ADJUSTMENT_OUT",
                    "EXPIRED_WRITE_OFF", "SALE")) {
                db.update("INSERT INTO " + SCHEMA + ".stock_movement (product_id, type, quantity, user_id, created_at) "
                        + "VALUES (1, ?, ?, 1, now())", type, type.equals("LOT_IN") ? 10 : -1);
            }

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            assertThat(db.queryForList("SELECT name FROM " + SCHEMA + ".output_type ORDER BY id", String.class))
                    .containsExactly("Merma", "Producto dañado", "Consumo interno", "Ajuste");
            assertThat(db.queryForList("SELECT DISTINCT active FROM " + SCHEMA + ".output_type", Boolean.class))
                    .containsExactly(true);
            List<Map<String, Object>> rows = db.queryForList("SELECT m.type, t.name AS type_name FROM " + SCHEMA
                    + ".stock_movement m LEFT JOIN " + SCHEMA + ".output_type t ON t.id = m.output_type_id "
                    + "ORDER BY m.id");
            assertThat(rows).hasSize(7);
            assertThat(rows).extracting(r -> r.get("type")).containsExactly("LOT_IN", "WASTE_OUT", "DAMAGED_OUT",
                    "INTERNAL_USE_OUT", "ADJUSTMENT_OUT", "EXPIRED_WRITE_OFF", "SALE");
            assertThat(rows).extracting(r -> r.get("type_name")).containsExactly(null, "Merma", "Producto dañado",
                    "Consumo interno", "Ajuste", null, null);
            // El CHECK recreado admite MANUAL_OUT y sigue rechazando valores desconocidos.
            db.update("INSERT INTO " + SCHEMA + ".stock_movement (product_id, type, quantity, user_id, created_at, "
                    + "previous_stock, new_stock, origin) VALUES (1, 'MANUAL_OUT', -1, 1, now(), 4, 3, 'INVENTORY')");
            assertThatThrownBy(() -> db.update("INSERT INTO " + SCHEMA + ".stock_movement "
                    + "(product_id, type, quantity, user_id, created_at, previous_stock, new_stock, origin) "
                    + "VALUES (1, 'OTRO', -1, 1, now(), 3, 2, 'INVENTORY')"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    @Test
    @DisplayName("CA3 en la base migrada existen la columna stock_movement.output_type_id y su índice")
    void ca3SchemaShape() {
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() "
                        + "AND table_name = 'stock_movement' AND column_name = 'output_type_id'", Long.class))
                .isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema() "
                        + "AND indexname = 'ix_stock_movement_output_type'", Long.class)).isEqualTo(1L);
    }
}
