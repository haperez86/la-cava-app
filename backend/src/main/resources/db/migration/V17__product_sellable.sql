-- Los insumos se controlan solo en Inventario; el Menu muestra solo lo vendible.
-- Aditiva: todo producto existente queda vendible y no se borra nada.
ALTER TABLE product ADD COLUMN sellable boolean NOT NULL DEFAULT true;
