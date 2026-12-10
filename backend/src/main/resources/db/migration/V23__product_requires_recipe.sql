-- Ajustes funcionales Fase 2: marca explicita «requiere receta» (aprobada por el dueño, D#). Aditiva: una columna
-- nueva con default false (todos los productos actuales quedan sin marca) y un CHECK que solo se cumple trivialmente
-- con los datos existentes (la marca esta en false). La marca solo aplica a productos que no controlan existencias.
ALTER TABLE product ADD COLUMN requires_recipe boolean NOT NULL DEFAULT FALSE;
ALTER TABLE product ADD CONSTRAINT ck_product_requires_recipe_untracked
    CHECK (NOT (requires_recipe AND tracks_stock));
