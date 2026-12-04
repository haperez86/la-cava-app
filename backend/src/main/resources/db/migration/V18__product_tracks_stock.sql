-- El menu comercial es independiente de Inventario: los combos y otros productos sin stock se venden sin lotes.
-- Aditiva: todo producto existente (incluidos los de la categoria "Combos") sigue controlando existencias y no se
-- toca ningun otro dato; los productos sin control se marcan despues, de forma explicita.
ALTER TABLE product ADD COLUMN tracks_stock boolean NOT NULL DEFAULT true;
