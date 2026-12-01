-- Fase 3 (estabilizacion): historial de caja, observaciones del arqueo, instantanea del conteo y cierre con cuentas
-- abiertas (S16). Migracion SOLO ADITIVA: columnas nuevas NULLABLE y una tabla nueva; ningun valor existente cambia y
-- ninguna restriccion previa se modifica.
--
-- Compatibilidad con datos historicos:
--   * Turnos ya cerrados: todo lo nuevo queda en NULL. La API lo lee como "sin observaciones", "sin instantanea" y
--     "cerrado sin cuentas abiertas registradas" (closed_with_open_accounts_* NULL = no se registro).
--   * Turno abierto durante la migracion con conteo guardado: no tiene instantanea (count_saved_at NULL); la API
--     lo reporta como conteo desactualizado y exige volver a guardar el conteo antes de cerrar.
--   * El efectivo esperado sigue siendo base + facturas CASH + entradas - salidas; los digitales no lo alteran.

ALTER TABLE cash_session ADD COLUMN observations                     varchar(500);
ALTER TABLE cash_session ADD COLUMN count_saved_at                   timestamptz;
ALTER TABLE cash_session ADD COLUMN count_cash_sales                 numeric(14,2);
ALTER TABLE cash_session ADD COLUMN count_cash_in                    numeric(14,2);
ALTER TABLE cash_session ADD COLUMN count_cash_out                   numeric(14,2);
ALTER TABLE cash_session ADD COLUMN count_expected_cash              numeric(14,2);
ALTER TABLE cash_session ADD COLUMN closed_with_open_accounts_count  integer;
ALTER TABLE cash_session ADD COLUMN closed_with_open_accounts_total  numeric(14,2);

ALTER TABLE cash_session ADD CONSTRAINT ck_cash_session_open_accounts CHECK (
    (closed_with_open_accounts_count IS NULL AND closed_with_open_accounts_total IS NULL)
    OR (status = 'CLOSED' AND closed_with_open_accounts_count > 0 AND closed_with_open_accounts_total >= 0));

-- Instantanea por balde de lo esperado cuando se guardo el conteo (total y numero de facturas del turno).
CREATE TABLE cash_count_snapshot (
    cash_session_id bigint        NOT NULL REFERENCES cash_session (id),
    payment_method  varchar(10)   NOT NULL,
    legacy          boolean       NOT NULL DEFAULT false,
    total           numeric(14,2) NOT NULL DEFAULT 0,
    bills_count     integer       NOT NULL DEFAULT 0,
    CONSTRAINT pk_cash_count_snapshot PRIMARY KEY (cash_session_id, payment_method, legacy),
    CONSTRAINT ck_cash_count_snapshot_method CHECK (payment_method IN ('TRANSFER', 'CARD', 'NEQUI', 'DAVIPLATA')),
    CONSTRAINT ck_cash_count_snapshot_legacy CHECK (NOT legacy OR payment_method = 'TRANSFER'),
    CONSTRAINT ck_cash_count_snapshot_amounts CHECK (total >= 0 AND bills_count >= 0)
);
