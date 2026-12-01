package co.lacava.gestion.cash.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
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

/**
 * S16 (g): la migración V16 es aditiva: sobre datos V15 existentes conserva todo y deja NULL en lo nuevo. Corre en un
 * esquema propio de {@code lacava_test}: nunca toca otra base.
 */
class CashHistoryMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "t3_cash_history";
    private static final Timestamp T0 = Timestamp.from(Instant.parse("2026-03-01T10:00:00Z"));

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("S16(g) V16 conserva turnos, movimientos, conteos, conciliaciones y facturas de V15; lo nuevo queda en NULL")
    void migrationKeepsV15DataAndLeavesNewColumnsNull() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("15").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            seed(db);
            String sessionColumns = "id, status, opening_amount, opened_by, opened_at, closed_by, closed_at, "
                    + "expected_cash, counted_cash, difference";
            List<Map<String, Object>> sessionsBefore = db.queryForList("SELECT " + sessionColumns + " FROM " + SCHEMA
                    + ".cash_session ORDER BY id");
            List<Map<String, Object>> billsBefore = db.queryForList("SELECT * FROM " + SCHEMA + ".bill ORDER BY id");
            List<Map<String, Object>> movementsBefore = db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_movement ORDER BY id");
            List<Map<String, Object>> countsBefore = db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_count ORDER BY cash_session_id, denomination");
            List<Map<String, Object>> reconBefore = db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_reconciliation ORDER BY cash_session_id, payment_method, legacy");
            assertThat(sessionsBefore).hasSize(2);

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            assertThat(db.queryForList("SELECT " + sessionColumns + " FROM " + SCHEMA + ".cash_session ORDER BY id"))
                    .isEqualTo(sessionsBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA + ".bill ORDER BY id")).isEqualTo(billsBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA + ".cash_movement ORDER BY id"))
                    .isEqualTo(movementsBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA + ".cash_count ORDER BY cash_session_id, denomination"))
                    .isEqualTo(countsBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_reconciliation ORDER BY cash_session_id, payment_method, legacy")).isEqualTo(reconBefore);

            // Todo lo nuevo queda en NULL en los turnos existentes (cerrado y abierto).
            assertThat(db.queryForList("SELECT observations, count_saved_at, count_cash_sales, count_cash_in, "
                    + "count_cash_out, count_expected_cash, closed_with_open_accounts_count, "
                    + "closed_with_open_accounts_total FROM " + SCHEMA + ".cash_session"))
                    .allSatisfy(row -> assertThat(row.values()).containsOnlyNulls());
            assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA + ".cash_count_snapshot", Integer.class))
                    .isZero();

            // Los datos nuevos se pueden registrar y los CHECK protegen la coherencia.
            db.update("UPDATE " + SCHEMA + ".cash_session SET observations = 'ok', closed_with_open_accounts_count = 2, "
                    + "closed_with_open_accounts_total = 54000 WHERE id = 1");
            assertThatThrownBy(() -> db.update("UPDATE " + SCHEMA + ".cash_session SET "
                    + "closed_with_open_accounts_count = 1, closed_with_open_accounts_total = 10 WHERE id = 2"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            db.update("INSERT INTO " + SCHEMA + ".cash_count_snapshot (cash_session_id, payment_method, legacy, total, "
                    + "bills_count) VALUES (2, 'NEQUI', false, 5000, 1)");
            assertThatThrownBy(() -> db.update("INSERT INTO " + SCHEMA + ".cash_count_snapshot (cash_session_id, "
                    + "payment_method, legacy, total, bills_count) VALUES (2, 'CARD', true, 1, 1)"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    private static void seed(JdbcTemplate db) {
        String s = SCHEMA + ".";
        db.update("INSERT INTO " + s + "app_user (username, full_name, password_hash, role, created_at) "
                + "VALUES ('admin', 'Administrador', 'x', 'ADMIN', ?)", T0);
        db.update("INSERT INTO " + s + "dining_table (number, qr_token, pin, token_rotated_at, created_at) "
                + "VALUES (1, 'tok-1', '1234', ?, ?)", T0, T0);
        db.update("INSERT INTO " + s + "cash_session (status, opening_amount, opened_by, opened_at, closed_by, "
                + "closed_at, expected_cash, counted_cash, difference) VALUES ('CLOSED', 50000, 1, ?, 1, ?, "
                + "60000, 59000, -1000)", T0, T0);
        db.update("INSERT INTO " + s + "cash_session (status, opening_amount, opened_by, opened_at) "
                + "VALUES ('OPEN', 20000, 1, ?)", T0);
        db.update("INSERT INTO " + s + "bill (number, table_id, cash_session_id, cashier_id, payment_method, "
                + "transfer_reference, total, created_at, legacy_transfer) VALUES ('LC-2026-00001', 1, 1, 1, "
                + "'TRANSFER', 'TRF-1', 45000, ?, true)", T0);
        db.update("INSERT INTO " + s + "bill (number, table_id, cash_session_id, cashier_id, payment_method, "
                + "transfer_reference, total, created_at) VALUES ('LC-2026-00002', 1, 2, 1, 'NEQUI', 'N-1', "
                + "10000, ?)", T0);
        db.update("INSERT INTO " + s + "cash_movement (cash_session_id, type, amount, reason, user_id, created_at) "
                + "VALUES (1, 'IN', 5000, 'Cambio', 1, ?), (2, 'OUT', 2000, 'Hielo', 1, ?)", T0, T0);
        db.update("INSERT INTO " + s + "cash_count (cash_session_id, denomination, quantity) "
                + "VALUES (1, 50000, 1), (1, 1000, 9), (2, 20000, 1)");
        db.update("INSERT INTO " + s + "cash_reconciliation (cash_session_id, payment_method, legacy, expected, "
                + "reported, difference, bills_count) VALUES (1, 'TRANSFER', true, 45000, 45000, 0, 1), "
                + "(2, 'NEQUI', false, 10000, 9000, -1000, 1)");
    }
}
