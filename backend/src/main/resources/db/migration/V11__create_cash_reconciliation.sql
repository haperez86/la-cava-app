-- LCV-HU-32: conciliación de datáfono y transferencias por turno (D55, docs/02-modelo-datos.md)

-- Referencia bancaria de la transferencia: obligatoria al cobrar por TRANSFER (la exige el servicio de cobro).
ALTER TABLE bill ADD COLUMN transfer_reference varchar(40);

-- Una fila por turno y medio (solo datáfono y transferencia) con lo esperado (facturas del turno), lo reportado por
-- el datáfono o el banco y su diferencia. No hay fila mientras el reportado está pendiente.
CREATE TABLE cash_reconciliation (
    cash_session_id bigint        NOT NULL REFERENCES cash_session (id),
    payment_method  varchar(10)   NOT NULL,
    expected        numeric(14,2) NOT NULL DEFAULT 0,
    reported        numeric(14,2) NOT NULL DEFAULT 0,
    difference      numeric(14,2) NOT NULL DEFAULT 0,
    bills_count     integer       NOT NULL DEFAULT 0,
    CONSTRAINT pk_cash_reconciliation PRIMARY KEY (cash_session_id, payment_method),
    CONSTRAINT ck_cash_reconciliation_method CHECK (payment_method IN ('TRANSFER', 'CARD')),
    CONSTRAINT ck_cash_reconciliation_amounts CHECK (
        expected >= 0 AND reported >= 0 AND difference = reported - expected AND bills_count >= 0)
);
