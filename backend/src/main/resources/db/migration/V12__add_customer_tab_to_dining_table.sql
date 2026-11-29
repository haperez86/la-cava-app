-- LCV-HU-35 (D61, D62): cuenta de cliente (TAB) sobre dining_table. Migración aditiva: las filas existentes quedan
-- como TABLE y no se modifica ningún dato. number, qr_token y pin pasan a admitir nulos solo para TAB (CHECK por
-- tipo); las restricciones UNIQUE existentes ya admiten varios nulos, así que la unicidad de las mesas se conserva.

CREATE SEQUENCE tab_ticket_seq START WITH 1 INCREMENT BY 1;

ALTER TABLE dining_table
    ADD COLUMN kind          varchar(10) NOT NULL DEFAULT 'TABLE',
    ADD COLUMN customer_name varchar(80),
    ADD COLUMN ticket_number bigint,
    ADD COLUMN closed_at     timestamptz;

ALTER TABLE dining_table
    ALTER COLUMN number DROP NOT NULL,
    ALTER COLUMN qr_token DROP NOT NULL,
    ALTER COLUMN pin DROP NOT NULL;

ALTER TABLE dining_table
    ADD CONSTRAINT ck_dining_table_kind CHECK (kind IN ('TABLE', 'TAB')),
    ADD CONSTRAINT uk_dining_table_ticket_number UNIQUE (ticket_number),
    ADD CONSTRAINT ck_dining_table_by_kind CHECK (
        (kind = 'TABLE' AND number IS NOT NULL AND qr_token IS NOT NULL AND pin IS NOT NULL
            AND customer_name IS NULL AND ticket_number IS NULL)
        OR
        (kind = 'TAB' AND number IS NULL AND qr_token IS NULL AND pin IS NULL
            AND customer_name IS NOT NULL AND ticket_number IS NOT NULL));
