package co.lacava.gestion.billing.api;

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
 * S9 y S14: la migración V15 amplía los medios de pago sin alterar los registros existentes. Corre en un esquema propio
 * de {@code lacava_test}: nunca toca otra base.
 */
class PaymentMethodsMigrationTest extends IntegrationTest {

    private static final String SCHEMA = "t2_payment_methods";
    private static final Timestamp T0 = Timestamp.from(Instant.parse("2026-03-01T10:00:00Z"));
    // V16 agrega columnas a cash_session: esta prueba compara solo las columnas que existían al migrar V14 -> V15.
    private static final String SESSION_COLUMNS = "id, status, opening_amount, opened_by, opened_at, closed_by, "
            + "closed_at, expected_cash, counted_cash, difference";
    private static final String BILL_COLUMNS = "id, number, table_id, cash_session_id, cashier_id, payment_method, "
            + "approval_code, transfer_reference, received_amount, change_amount, total, customer_name, created_at";

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("S9/S14 V15 conserva cobros, facturas, caja y conciliaciones; TRANSFER histórico queda marcado y TRANSFER no se reclasifica")
    void migrationPreservesHistoricalPaymentsAndMarksLegacyTransfers() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("14").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            seedHistoricalData(db);

            List<Map<String, Object>> billsBefore = db.queryForList("SELECT " + BILL_COLUMNS + " FROM " + SCHEMA
                    + ".bill ORDER BY id");
            List<Map<String, Object>> linesBefore = db.queryForList("SELECT * FROM " + SCHEMA
                    + ".bill_line ORDER BY id");
            List<Map<String, Object>> movementsBefore = db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_movement ORDER BY id");
            List<Map<String, Object>> countsBefore = db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_count ORDER BY cash_session_id, denomination");
            List<Map<String, Object>> sessionsBefore = db.queryForList("SELECT " + SESSION_COLUMNS + " FROM " + SCHEMA
                    + ".cash_session ORDER BY id");
            List<Map<String, Object>> reconBefore = db.queryForList("SELECT cash_session_id, payment_method, expected, "
                    + "reported, difference, bills_count FROM " + SCHEMA
                    + ".cash_reconciliation ORDER BY cash_session_id, payment_method");
            assertThat(billsBefore).hasSize(4);

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            assertThat(db.queryForList("SELECT " + BILL_COLUMNS + " FROM " + SCHEMA + ".bill ORDER BY id"))
                    .isEqualTo(billsBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA + ".bill_line ORDER BY id")).isEqualTo(linesBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA + ".cash_movement ORDER BY id"))
                    .isEqualTo(movementsBefore);
            assertThat(db.queryForList("SELECT * FROM " + SCHEMA
                    + ".cash_count ORDER BY cash_session_id, denomination")).isEqualTo(countsBefore);
            assertThat(db.queryForList("SELECT " + SESSION_COLUMNS + " FROM " + SCHEMA + ".cash_session ORDER BY id"))
                    .isEqualTo(sessionsBefore);
            assertThat(db.queryForList("SELECT cash_session_id, payment_method, expected, reported, difference, "
                    + "bills_count FROM " + SCHEMA
                    + ".cash_reconciliation ORDER BY cash_session_id, payment_method")).isEqualTo(reconBefore);

            // Los TRANSFER siguen siendo TRANSFER y quedan marcados como históricos; CASH y CARD no.
            assertThat(db.queryForList("SELECT payment_method, legacy_transfer FROM " + SCHEMA
                    + ".bill ORDER BY id")).extracting(r -> r.get("payment_method") + ":" + r.get("legacy_transfer"))
                    .containsExactly("TRANSFER:true", "CASH:false", "CARD:false", "TRANSFER:true");
            assertThat(db.queryForList("SELECT payment_method, legacy FROM " + SCHEMA
                    + ".cash_reconciliation ORDER BY cash_session_id, payment_method"))
                    .extracting(r -> r.get("payment_method") + ":" + r.get("legacy"))
                    .containsExactly("CARD:false", "TRANSFER:true", "TRANSFER:true");

            // Un cobro nuevo no hereda la marca y un turno abierto puede mezclar los dos baldes de TRANSFER.
            db.update("INSERT INTO " + SCHEMA + ".bill (number, table_id, cash_session_id, cashier_id, "
                    + "payment_method, transfer_reference, total, created_at) "
                    + "VALUES ('LC-2026-00005', 1, 2, 1, 'TRANSFER', 'REF-NEW', 30000, ?)", T0);
            db.update("INSERT INTO " + SCHEMA + ".bill (number, table_id, cash_session_id, cashier_id, "
                    + "payment_method, transfer_reference, total, created_at) "
                    + "VALUES ('LC-2026-00006', 1, 2, 1, 'NEQUI', 'REF-NEQUI', 12000, ?)", T0);
            db.update("INSERT INTO " + SCHEMA + ".bill (number, table_id, cash_session_id, cashier_id, "
                    + "payment_method, transfer_reference, total, created_at) "
                    + "VALUES ('LC-2026-00007', 1, 2, 1, 'DAVIPLATA', 'REF-DAVI', 8000, ?)", T0);
            assertThat(db.queryForList("SELECT payment_method, legacy_transfer FROM " + SCHEMA
                    + ".bill WHERE id > 4 ORDER BY id")).extracting(r -> r.get("payment_method") + ":" + r.get("legacy_transfer"))
                    .containsExactly("TRANSFER:false", "NEQUI:false", "DAVIPLATA:false");
            db.update("INSERT INTO " + SCHEMA + ".cash_reconciliation (cash_session_id, payment_method, legacy, "
                    + "expected, reported, difference, bills_count) VALUES (2, 'TRANSFER', false, 30000, 30000, 0, 1)");
            assertThat(db.queryForObject("SELECT count(*) FROM " + SCHEMA
                    + ".cash_reconciliation WHERE cash_session_id = 2 AND payment_method = 'TRANSFER'", Integer.class))
                    .isEqualTo(2);

            // Solo TRANSFER admite la marca.
            assertThatThrownBy(() -> db.update("INSERT INTO " + SCHEMA + ".bill (number, table_id, cash_session_id, "
                    + "cashier_id, payment_method, transfer_reference, total, created_at, legacy_transfer) "
                    + "VALUES ('LC-2026-00008', 1, 2, 1, 'NEQUI', 'X', 1000, ?, true)", T0))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    private static void seedHistoricalData(JdbcTemplate db) {
        String s = SCHEMA + ".";
        db.update("INSERT INTO " + s + "app_user (username, full_name, password_hash, role, created_at) "
                + "VALUES ('admin', 'Administrador', 'x', 'ADMIN', ?)", T0);
        db.update("INSERT INTO " + s + "category (name) VALUES ('Vinos')");
        db.update("INSERT INTO " + s + "product (name, category_id, price, created_at, updated_at) "
                + "VALUES ('Copa', 1, 10000, ?, ?)", T0, T0);
        db.update("INSERT INTO " + s + "dining_table (number, qr_token, pin, token_rotated_at, created_at) "
                + "VALUES (1, 'tok-1', '1234', ?, ?)", T0, T0);
        // Turno 1 cerrado y turno 2 abierto al migrar.
        db.update("INSERT INTO " + s + "cash_session (status, opening_amount, opened_by, opened_at, closed_by, "
                + "closed_at, expected_cash, counted_cash, difference) VALUES ('CLOSED', 50000, 1, ?, 1, ?, "
                + "60000, 59000, -1000)", T0, T0);
        db.update("INSERT INTO " + s + "cash_session (status, opening_amount, opened_by, opened_at) "
                + "VALUES ('OPEN', 20000, 1, ?)", T0);
        db.update("INSERT INTO " + s + "bill (number, table_id, cash_session_id, cashier_id, payment_method, "
                + "transfer_reference, total, created_at) VALUES ('LC-2026-00001', 1, 1, 1, 'TRANSFER', 'TRF-1', "
                + "45000, ?)", T0);
        db.update("INSERT INTO " + s + "bill (number, table_id, cash_session_id, cashier_id, payment_method, "
                + "received_amount, change_amount, total, created_at) VALUES ('LC-2026-00002', 1, 1, 1, 'CASH', "
                + "20000, 5000, 15000, ?)", T0);
        db.update("INSERT INTO " + s + "bill (number, table_id, cash_session_id, cashier_id, payment_method, "
                + "approval_code, total, created_at) VALUES ('LC-2026-00003', 1, 2, 1, 'CARD', 'AP-9', 25000, ?)", T0);
        db.update("INSERT INTO " + s + "bill (number, table_id, cash_session_id, cashier_id, payment_method, "
                + "transfer_reference, total, created_at, customer_name) VALUES ('LC-2026-00004', 1, 2, 1, "
                + "'TRANSFER', 'TRF-2', 10000, ?, 'Ana')", T0);
        for (int bill = 1; bill <= 4; bill++) {
            db.update("INSERT INTO " + s + "bill_line (bill_id, product_id, product_name, unit_price, quantity, "
                    + "subtotal) VALUES (?, 1, 'Copa', 10000, 2, 20000)", bill);
        }
        db.update("INSERT INTO " + s + "cash_movement (cash_session_id, type, amount, reason, user_id, created_at) "
                + "VALUES (1, 'IN', 5000, 'Cambio', 1, ?), (2, 'OUT', 2000, 'Hielo', 1, ?)", T0, T0);
        db.update("INSERT INTO " + s + "cash_count (cash_session_id, denomination, quantity) "
                + "VALUES (1, 50000, 1), (1, 1000, 9)");
        db.update("INSERT INTO " + s + "cash_reconciliation (cash_session_id, payment_method, expected, reported, "
                + "difference, bills_count) VALUES (1, 'TRANSFER', 45000, 45000, 0, 1), "
                + "(1, 'CARD', 0, 0, 0, 0), (2, 'TRANSFER', 10000, 9000, -1000, 1)");
    }
}
