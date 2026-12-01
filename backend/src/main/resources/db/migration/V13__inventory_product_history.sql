-- LCV Inventario Fase 1 (D70-D73): datos de compra, categorías administrables y snapshots del kardex.
ALTER TABLE category ADD COLUMN description varchar(120);
ALTER TABLE category ADD COLUMN active boolean NOT NULL DEFAULT true;

ALTER TABLE product ADD COLUMN control_unit varchar(30) NOT NULL DEFAULT 'UNIDAD';
ALTER TABLE product ADD COLUMN purchase_presentation varchar(80);
ALTER TABLE product ADD COLUMN purchase_cost numeric(14,2);
ALTER TABLE product ADD COLUMN supplier varchar(80);
ALTER TABLE product ADD CONSTRAINT ck_product_purchase_cost CHECK (purchase_cost IS NULL OR purchase_cost > 0);

ALTER TABLE stock_movement ADD COLUMN previous_stock integer;
ALTER TABLE stock_movement ADD COLUMN new_stock integer;
ALTER TABLE stock_movement ADD COLUMN origin varchar(24) NOT NULL DEFAULT 'LEGACY';

WITH running_stock AS (
    SELECT id,
           sum(quantity) OVER (PARTITION BY product_id ORDER BY created_at, id
               ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS new_stock
    FROM stock_movement
)
UPDATE stock_movement movement
SET new_stock = running_stock.new_stock,
    previous_stock = running_stock.new_stock - movement.quantity
FROM running_stock
WHERE movement.id = running_stock.id;

ALTER TABLE stock_movement ALTER COLUMN previous_stock SET NOT NULL;
ALTER TABLE stock_movement ALTER COLUMN new_stock SET NOT NULL;
ALTER TABLE stock_movement DROP CONSTRAINT ck_stock_movement_type;
ALTER TABLE stock_movement ADD CONSTRAINT ck_stock_movement_type CHECK (type IN ('LOT_IN', 'SALE',
    'ORDER_CANCEL_RETURN', 'WASTE_OUT', 'DAMAGED_OUT', 'INTERNAL_USE_OUT', 'ADJUSTMENT_OUT', 'ADJUSTMENT_IN',
    'MANUAL_OUT', 'EXPIRED_WRITE_OFF'));
