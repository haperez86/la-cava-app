package co.lacava.gestion.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import co.lacava.gestion.support.IntegrationTest;

class InventoryHistoryMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "t4_inv_history";

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("T4 V13 conserva movimientos históricos y les asigna origen LEGACY y snapshots reproducibles")
    void migrationPreservesHistoryAndBackfillsHistoryFields() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("12").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            db.update("INSERT INTO " + SCHEMA + ".app_user (username, full_name, password_hash, role, created_at) "
                    + "VALUES ('admin', 'Administrador', 'x', 'ADMIN', ?)",
                    Timestamp.from(Instant.parse("2026-03-01T00:00:00Z")));
            db.update("INSERT INTO " + SCHEMA + ".category (name) VALUES ('Vinos')");
            db.update("INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at) "
                    + "VALUES ('Copa', 1, 100, ?, ?)", Timestamp.from(Instant.parse("2026-03-01T00:00:00Z")),
                    Timestamp.from(Instant.parse("2026-03-01T00:00:00Z")));
            db.update("INSERT INTO " + SCHEMA + ".stock_movement (product_id, type, quantity, user_id, created_at) "
                    + "VALUES (1, 'LOT_IN', 5, 1, ?), (1, 'MANUAL_OUT', -2, 1, ?), (1, 'SALE', -1, 1, ?)",
                    Timestamp.from(Instant.parse("2026-03-01T01:00:00Z")),
                    Timestamp.from(Instant.parse("2026-03-01T02:00:00Z")),
                    Timestamp.from(Instant.parse("2026-03-01T03:00:00Z")));

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            List<Map<String, Object>> history = db.queryForList("SELECT type, quantity, previous_stock, new_stock, "
                    + "origin FROM " + SCHEMA + ".stock_movement ORDER BY id");
            assertThat(history).hasSize(3);
            assertThat(history).extracting(row -> row.get("type"))
                    .containsExactly("LOT_IN", "MANUAL_OUT", "SALE");
            assertThat(history).extracting(row -> row.get("quantity")).containsExactly(5, -2, -1);
            assertThat(history).extracting(row -> row.get("previous_stock")).containsExactly(0, 5, 3);
            assertThat(history).extracting(row -> row.get("new_stock")).containsExactly(5, 3, 2);
            assertThat(history).extracting(row -> row.get("origin")).containsExactly("LEGACY", "LEGACY", "LEGACY");

            assertThat(db.queryForObject("SELECT active FROM " + SCHEMA + ".category WHERE id = 1", Boolean.class))
                    .isTrue();
            assertThat(db.queryForObject("SELECT control_unit FROM " + SCHEMA + ".product WHERE id = 1", String.class))
                    .isEqualTo("UNIDAD");
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }
}
