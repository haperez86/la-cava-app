-- P8 (Fase 3): inventario por porciones y shots. Aditiva: ambas columnas nulas; ningun dato cambia.
-- El stock de estos productos se cuenta en porciones o shots enteros (D71); portions_per_presentation
-- es la razon configurada por el dueño y solo sirve para derivar presentaciones equivalentes.
ALTER TABLE product ADD COLUMN portion_kind varchar(10);
ALTER TABLE product ADD COLUMN portions_per_presentation integer;

ALTER TABLE product ADD CONSTRAINT product_portion_kind_check
    CHECK (portion_kind IN ('PORTION', 'SHOT'));
ALTER TABLE product ADD CONSTRAINT product_portions_per_presentation_check
    CHECK (portions_per_presentation > 0);
ALTER TABLE product ADD CONSTRAINT product_portions_both_or_none_check
    CHECK ((portion_kind IS NULL AND portions_per_presentation IS NULL)
        OR (portion_kind IS NOT NULL AND portions_per_presentation IS NOT NULL));
