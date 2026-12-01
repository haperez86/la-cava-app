-- Estabilización Fase 1 (S7): claves de idempotencia para crear pedidos y cobrar cuentas.
-- La fila se inserta en la misma transacción de la operación: un rollback la borra y el reintento se ejecuta normal.
CREATE TABLE idempotency_key (
    id            bigserial PRIMARY KEY,
    key           varchar(80)  NOT NULL,
    user_id       bigint       NOT NULL,
    operation     varchar(40)  NOT NULL,
    request_hash  varchar(64)  NOT NULL,
    status        integer,
    response_body text,
    created_at    timestamptz  NOT NULL,
    CONSTRAINT uq_idempotency_key UNIQUE (key, user_id, operation)
);
