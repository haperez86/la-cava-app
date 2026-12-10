package co.lacava.gestion.menu.api;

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

/** V20 (P8) es aditiva: columnas nulas, datos y movimientos intactos, y los CHECK exigen tipo y razón juntos. */
class ProductPortionsMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "mig_portions";

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("V20 deja portion_kind y portions_per_presentation nulos en todo producto existente sin tocar filas, lotes ni movimientos")
    void migrationIsAdditive() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("19").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            db.update("INSERT INTO " + SCHEMA + ".app_user (username, full_name, password_hash, role, created_at) "
                    + "VALUES ('admin', 'Administrador', 'x', 'ADMIN', now())");
            db.update("INSERT INTO " + SCHEMA + ".category (name) VALUES ('Bebidas')");
            db.update("INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at) "
                    + "VALUES ('Cerveza', 1, 9000, now(), now()), ('Queso', 1, 1000, now(), now())");
            db.update("INSERT INTO " + SCHEMA + ".stock_lot (product_id, quantity_received, quantity_available, "
                    + "expires_on, received_at, created_by) VALUES (1, 10, 8, '2030-01-01', now(), 1)");
            db.update("INSERT INTO " + SCHEMA + ".stock_movement (product_id, lot_id, type, quantity, user_id, "
                    + "created_at, previous_stock, new_stock) VALUES (1, 1, 'LOT_IN', 10, 1, now(), 0, 10)");

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            List<Map<String, Object>> rows = db.queryForList("SELECT name, price, portion_kind, "
                    + "portions_per_presentation FROM " + SCHEMA + ".product ORDER BY id");
            assertThat(rows).extracting(r -> r.get("name")).containsExactly("Cerveza", "Queso");
            assertThat(rows).extracting(r -> r.get("portion_kind")).containsOnlyNulls();
            assertThat(rows).extracting(r -> r.get("portions_per_presentation")).containsOnlyNulls();
            assertThat(db.queryForObject("SELECT quantity_available FROM " + SCHEMA + ".stock_lot", Integer.class))
                    .isEqualTo(8);
            assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA + ".stock_movement", Long.class))
                    .isEqualTo(1L);

            String insert = "INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at, "
                    + "portion_kind, portions_per_presentation) VALUES (?, 1, 1000, now(), now(), ?, ?)";
            assertThat(db.update(insert, "Shot aguardiente", "SHOT", 20)).isEqualTo(1);
            assertThat(db.update(insert, "Porción queso", "PORTION", 32)).isEqualTo(1);
            assertThatThrownBy(() -> db.update(insert, "Solo tipo", "SHOT", null))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> db.update(insert, "Solo razón", null, 5))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> db.update(insert, "Razón cero", "PORTION", 0))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> db.update(insert, "Tipo raro", "BOTTLE", 5))
                    .isInstanceOf(DataIntegrityViolationException.class);

            // Ninguna columna de costo por porción o shot en la tabla de productos.
            assertThat(db.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema = ? "
                    + "AND table_name = 'product' AND (column_name LIKE '%portion%' OR column_name LIKE '%shot%')",
                    String.class, SCHEMA)).containsExactlyInAnyOrder("portion_kind", "portions_per_presentation");
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }
}
