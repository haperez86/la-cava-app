-- Fase 2 (estabilizacion): NEQUI y DAVIPLATA como medios de pago independientes y marca de TRANSFER historico (S1, S9, S14).
--
-- Interpretacion de los registros antiguos (solo se agregan columnas y se amplian CHECK; ningun valor existente cambia):
--   * Todo cobro con payment_method = 'TRANSFER' que ya existia al aplicar esta migracion sigue siendo 'TRANSFER' y queda
--     con legacy_transfer = true: es una transferencia "sin especificar" (se desconoce si fue Nequi, Daviplata u otro
--     banco). No se reclasifica automaticamente.
--   * Los cobros posteriores nacen con legacy_transfer = false; TRANSFER nuevo es una transferencia bancaria, y NEQUI y
--     DAVIPLATA son medios propios.
--   * cash_reconciliation: las filas existentes de TRANSFER quedan con legacy = true (conciliacion del balde historico).
--     El balde de conciliacion es (turno, medio, legacy): un turno abierto durante la migracion puede mezclar facturas
--     TRANSFER historicas y nuevas y las concilia por separado.
--   * El efectivo esperado sigue sumando solo CASH; los medios digitales nunca generan movimientos de efectivo.

ALTER TABLE bill DROP CONSTRAINT ck_bill_payment_method;
ALTER TABLE bill ADD CONSTRAINT ck_bill_payment_method
    CHECK (payment_method IN ('CASH', 'TRANSFER', 'CARD', 'NEQUI', 'DAVIPLATA'));

ALTER TABLE bill ADD COLUMN legacy_transfer boolean NOT NULL DEFAULT false;
UPDATE bill SET legacy_transfer = true WHERE payment_method = 'TRANSFER';
ALTER TABLE bill ADD CONSTRAINT ck_bill_legacy_transfer
    CHECK (NOT legacy_transfer OR payment_method = 'TRANSFER');

ALTER TABLE cash_reconciliation DROP CONSTRAINT ck_cash_reconciliation_method;
ALTER TABLE cash_reconciliation ADD CONSTRAINT ck_cash_reconciliation_method
    CHECK (payment_method IN ('TRANSFER', 'CARD', 'NEQUI', 'DAVIPLATA'));

ALTER TABLE cash_reconciliation ADD COLUMN legacy boolean NOT NULL DEFAULT false;
UPDATE cash_reconciliation SET legacy = true WHERE payment_method = 'TRANSFER';
ALTER TABLE cash_reconciliation ADD CONSTRAINT ck_cash_reconciliation_legacy
    CHECK (NOT legacy OR payment_method = 'TRANSFER');

ALTER TABLE cash_reconciliation DROP CONSTRAINT pk_cash_reconciliation;
ALTER TABLE cash_reconciliation ADD CONSTRAINT pk_cash_reconciliation
    PRIMARY KEY (cash_session_id, payment_method, legacy);
