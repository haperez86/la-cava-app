# 02 · Modelo de datos — La Cava (PostgreSQL)

Convenciones: `id BIGINT GENERATED ALWAYS AS IDENTITY`; dinero `NUMERIC(14,2)`; instantes `TIMESTAMPTZ`; fechas de calendario `DATE`; enums como `VARCHAR` con `CHECK`.

## Diagrama

```mermaid
erDiagram
  category ||--o{ product : agrupa
  product ||--o{ stock_lot : tiene
  stock_lot ||--o{ stock_movement : registra
  dining_table ||--o{ customer_order : recibe
  app_user ||--o{ customer_order : atiende
  customer_order ||--|{ order_item : contiene
  order_item ||--|{ order_item_lot : consume
  stock_lot ||--o{ order_item_lot : "es consumido"
  bill ||--|{ customer_order : cierra
  bill ||--|{ bill_line : contiene
  cash_session ||--o{ bill : contiene
  cash_session ||--o{ cash_movement : contiene
  app_user ||--o{ notification : recibe
```

## Tablas

### app_user
`id`, `username` varchar(40) único en minúsculas, `full_name` varchar(80), `password_hash`, `role` (`ADMIN`, `CASHIER`, `WAITER`, `KITCHEN`), `active` boolean, `created_at`.

### category
`id`, `name` varchar(40) `UNIQUE (lower(name))`, `description` varchar(120), `active` boolean `NOT NULL DEFAULT true`. Las categorías inactivas se conservan para productos existentes, pero no admiten asignaciones nuevas.

### product
| Columna | Tipo | Reglas |
|---|---|---|
| id | bigint PK | |
| name | varchar(60) | `UNIQUE (lower(name))` |
| category_id | FK | |
| price | numeric(14,2) | `> 0` |
| description | varchar(120) | |
| icon | varchar(16) | emoji |
| tracks_stock | boolean | `true` por defecto (V18). `false` = se vende sin lotes ni existencias y no aparece en Inventario (D82). |
| requires_recipe | boolean NOT NULL | `false` por defecto (V23, D83). Marca explícita: el producto no se vende si no tiene al menos una línea de receta. `CHECK ck_product_requires_recipe_untracked`: `NOT (requires_recipe AND tracks_stock)` (solo con `tracks_stock = false`). No la fija ninguna regla: la decide el dueño |
| sellable | boolean | `true` por defecto (V17). `false` = insumo solo de Inventario; no sale en Menú ni se puede pedir (D80) |
| min_stock | integer NOT NULL, default 0 | `>= 0`. `0` = sin mínimo (sin alerta ni `LOW`); opcional y solo editable desde Inventario (D79) |
| control_unit | varchar(30) | `UNIDAD` por defecto para productos existentes |
| purchase_presentation | varchar(80) | presentación comercial de compra; texto informativo (p. ej. «500 gr»), sin cálculos |
| portion_kind | varchar(10) | nullable (V20, P8). `PORTION` o `SHOT`: el stock del producto se cuenta en porciones o shots enteros (D71). `NULL` = comportamiento de siempre. Al informarlo, `control_unit` pasa a «Porción» o «Shot». Solo con `tracks_stock = true` |
| portions_per_presentation | integer | nullable (V20, P8). `> 0`: cuántas porciones o shots salen de una presentación, configurado a mano por el dueño. Ambos campos (`portion_kind` y este) vienen juntos o ninguno (CHECK). Las «presentaciones disponibles» se derivan (`floor(disponible / razón)`), no se guardan; no hay costo por porción ni por shot. Con movimientos o existencias no puede cambiarse ni quitarse (422) |
| purchase_cost | numeric(14,2) | nullable; si se informa, `> 0` |
| supplier | varchar(80) | nullable |
| active | boolean | |
| season_name | varchar(40) | nullable |
| season_until | date | obligatorio si `season_name` no es nulo (`CHECK`) |
| created_at, updated_at | timestamptz | |

### recipe_line
Receta de una preparación (V19, P6): sin cabecera, la receta de un producto son sus líneas. Plana: un insumo no tiene receta propia.
| Columna | Tipo | Reglas |
|---|---|---|
| id | bigint PK | |
| product_id | FK `product` | La preparación. Debe tener `tracks_stock = false` |
| ingredient_id | FK `product` | El insumo. Debe tener `tracks_stock = true` y ser distinto de `product_id` |
| quantity | integer | `> 0`, en la `control_unit` del insumo (sin conversiones, D71) |
| | | `UNIQUE (product_id, ingredient_id)` |

### combo_component, combo_option_group y combo_option (V21, P7)

Composición de un combo (producto con `tracks_stock = false`). Las recetas siguen planas (P6); el combo referencia productos vendibles.

| Tabla | Campos clave |
|---|---|
| combo_component | `combo_id` y `component_id` (FK `product`, distintos, únicos juntos), `quantity > 0`, `sort_order`. Componente fijo |
| combo_option_group | `combo_id` (FK `product`), `name` (varchar(60), único por combo), `sort_order`. Grupo de elección: el cliente escoge una opción al pedir |
| combo_option | `group_id` (FK `combo_option_group`, `ON DELETE CASCADE`), `product_id` (FK `product`, único por grupo), `active`, `sort_order` |

Reglas (en backend, 422): componentes y opciones son productos vendibles (no insumos sueltos) y no pueden ser a su vez combos; «combo» = producto de la categoría «Combos» (campo calculado `isCombo` en la respuesta de producto, sin columna) o con composición propia (`comboConfigured`); un combo con composición no puede tener receta propia ni controlar stock, y viceversa (evita descontar dos veces).

### stock_lot
| Columna | Tipo | Reglas |
|---|---|---|
| id | bigint PK | |
| product_id | FK | índice `(product_id, expires_on)` |
| quantity_received | integer | `> 0` |
| quantity_available | integer | `>= 0` y `<= quantity_received` |
| expires_on | date | no nulo |
| season_name | varchar(40) | nullable |
| received_at | timestamptz | |
| created_by | FK → app_user | |
| version | bigint | `@Version` |

### stock_movement
`id`, `product_id`, `lot_id` (nullable solo en eventos agregados), `type` (`LOT_IN`, `SALE`, `ORDER_CANCEL_RETURN`, `WASTE_OUT`, `DAMAGED_OUT`, `INTERNAL_USE_OUT`, `ADJUSTMENT_OUT`, `ADJUSTMENT_IN`, `MANUAL_OUT`, `EXPIRED_WRITE_OFF`), `output_type_id` (FK → `output_type`, nullable, con índice), `quantity` integer con signo, `previous_stock`, `new_stock` (existencia agregada antes/después), `origin`, `note`, `order_id` nullable, `user_id`, `created_at`. La V13 conserva los movimientos históricos, completa snapshots acumulando la cantidad con signo por producto y marca su origen `LEGACY`; los eventos nuevos identifican `INVENTORY`, `ORDERS` o `INITIAL_STOCK`. Las salidas manuales nuevas se guardan como `MANUAL_OUT` con su `output_type_id`; los tipos `*_OUT` históricos conservan su `type` y la migración V9 les completó `output_type_id` (D58). El historial expuesto por API es de solo lectura.

### output_type
`id`, `name` varchar(40) (único sin distinguir mayúsculas), `active` boolean. Sembrada con Merma, Producto dañado, Consumo interno y Ajuste (HU-25, D53). Un tipo con movimientos no se elimina, solo se desactiva.

### dining_table
`id`, `kind` (`TABLE`/`TAB`, por defecto `TABLE`; V12, D62), `number` integer único, `qr_token` varchar(64) único (HMAC), `pin` char(4), `active` boolean, `token_rotated_at`, `customer_name` varchar(80), `ticket_number` bigint único (de la secuencia continua `tab_ticket_seq`), `closed_at` timestamptz. `number`, `qr_token` y `pin` son nulos solo en `TAB`; `customer_name` y `ticket_number` son obligatorios solo en `TAB` (CHECK `ck_dining_table_by_kind`). Una cuenta de cliente (`TAB`, D61) se cierra al cobrarla (`closed_at`). Los nombres internos (`table`, `tableId`) se conservan.

### customer_order
| Columna | Tipo | Reglas |
|---|---|---|
| id | bigint PK | el número visible del pedido es el `id` |
| table_id | FK | |
| waiter_id | FK → app_user (rol `WAITER`) | |
| created_by | FK → app_user | quien lo registró |
| status | varchar(16) | `PENDING`, `IN_PREPARATION`, `READY`, `DELIVERED`, `CLOSED`, `CANCELLED` |
| note | varchar(140) | |
| created_at, started_at, ready_at, delivered_at, closed_at, cancelled_at | timestamptz | según el estado |
| cancel_reason | varchar(120) | obligatorio si `CANCELLED` |
| bill_id | FK nullable | al cobrar |
| version | bigint | |

Índices: `(table_id) WHERE status IN ('PENDING','IN_PREPARATION','READY','DELIVERED')`, `(waiter_id, status)`, `(status, created_at)`.

### order_item
`id`, `order_id`, `product_id`, `product_name` (copia), `unit_price` (copia), `quantity` integer `> 0`, `note` varchar(80).

### order_item_lot
`order_item_id`, `lot_id`, `quantity` integer `> 0`. PK `(order_item_id, lot_id)`. Permite devolver al lote exacto si se cancela el pedido. Con combos (P7), la demanda se **suma por (ítem, producto consumido)** antes de repartir lotes, de modo que un ítem nunca aporte dos registros al mismo lote.

### order_item_selection (V22, P7)
`id`, `order_item_id` (FK `order_item`), `group_name` varchar(60) (copia), `option_product_id` (FK `product`), `option_name` varchar(120) (copia), `sort_order`. Único `(order_item_id, group_name)`. Guarda la opción elegida por grupo de un combo; los nombres se copian para conservarlos aunque el catálogo cambie. Sin FK a los grupos (la configuración puede editarse). Una línea con cantidad N aplica la misma selección a las N unidades; selecciones distintas van en líneas distintas. La factura no muestra selecciones (fuera de alcance).

### notification
`id`, `user_id` (destinatario), `type` (`ORDER_READY`, `ORDER_CREATED`), `order_id`, `table_number`, `message` varchar(160), `created_at`, `read_at` nullable. Índice `(user_id) WHERE read_at IS NULL`.
Los avisos de `ORDER_CREATED` van a cada usuario activo con rol `KITCHEN`.

### cash_session, cash_movement, cash_count
V16 (D78, solo aditiva): `cash_session` gana columnas nullable `observations` (500), `count_saved_at`, `count_cash_sales`, `count_cash_in`, `count_cash_out`, `count_expected_cash`, `closed_with_open_accounts_count` y `closed_with_open_accounts_total` (CHECK: solo en turnos CLOSED con count > 0), y la tabla nueva `cash_count_snapshot` (turno, medio, legacy, total, facturas) con la instantánea de esperados por balde al guardar el conteo. Los turnos cerrados antes de V16 quedan con NULL y se leen sin error (`observations`, `closedWithOpenAccounts` y `countSavedAt` nulos, `countStale=false`).
Igual que en Proto: un solo turno `OPEN` (índice único parcial), base, apertura y cierre, esperado/contado/diferencia, movimientos `IN`/`OUT` con concepto y conteo por denominación.

### cash_reconciliation (HU-32, D55)
Conciliación de datáfono y transferencias por turno (V11). PK `(cash_session_id, payment_method)` con `payment_method` en `TRANSFER`, `CARD`; `expected` = suma de las facturas del turno por ese medio, `reported` = lo que digita el Administrador (datáfono: cierre de lote; transferencias: extracto del banco), `difference` = `reported − expected` (CHECK), `bills_count`; todos `NUMERIC(14,2)` salvo el conteo. No hay fila mientras el reportado está pendiente. Al guardar el arqueo se crea o actualiza (o se borra si se deja vacío); al cerrar se recalcula el esperado y los medios sin facturas ni reportado cierran con 0. El estado (Pendiente, Exacto, Faltante, Sobrante) se calcula y no se guarda.
V15 (D77) amplía el CHECK de `payment_method` con `NEQUI` y `DAVIPLATA`, añade `legacy boolean NOT NULL DEFAULT false` (true en las filas `TRANSFER` existentes) y cambia la PK a `(cash_session_id, payment_method, legacy)`: un turno abierto durante la migración concilia por separado la transferencia histórica y la nueva. Los baldes de conciliación son medio + marca.

**Migración V15, lectura de los registros antiguos y reversión.** Todo `TRANSFER` anterior a V15 sigue siendo `TRANSFER` con la marca `true`; no se reclasifica como Nequi ni Daviplata. Flyway Community no tiene rollback automático: revertir a mano sería quitar las columnas `legacy_transfer` y `legacy`, restaurar la PK `(cash_session_id, payment_method)` y los CHECK previos, y solo es seguro si no existen cobros `NEQUI`/`DAVIPLATA` ni baldes duplicados. Antes de aplicarla en una base con datos reales: respaldo verificable.

### bill (factura)
| Columna | Tipo | Reglas |
|---|---|---|
| id | bigint PK | |
| number | varchar(16) | único: `'LC-' || año || '-' || lpad(nextval('bill_number_seq'), 5, '0')` |
| table_id | FK | |
| cash_session_id | FK | |
| cashier_id | FK → app_user | |
| payment_method | `CASH`, `TRANSFER`, `CARD`, `NEQUI`, `DAVIPLATA` | |
| legacy_transfer | boolean NOT NULL, default false | V15 (D77). `true` solo en los cobros `TRANSFER` anteriores a la migración (se muestran «Transferencia sin especificar»); los cobros nuevos llevan `false`. Un CHECK impide la marca en otro medio. |
| approval_code | varchar(40) | obligatorio si `CARD` (V10 lo ensancha a 40) |
| transfer_reference | varchar(40) | referencia bancaria; la exige el servicio de cobro si `TRANSFER` (V11, HU-32, D55); sin CHECK para no invalidar facturas previas |
| received_amount, change_amount | numeric(14,2) | solo `CASH` |
| total | numeric(14,2) | |
| customer_name, customer_doc, customer_email | varchar | opcionales |
| created_at | timestamptz | |

### bill_line
`id`, `bill_id`, `product_id`, `product_name`, `unit_price`, `quantity`, `subtotal`. Ítems consolidados por producto y precio (lo que se imprime).

## Datos de ejemplo (perfil `local`)
Los productos de la demo (Tabla La Cava, Tabla para dos, Copa de vino tinto, Vino botella, Cóctel de frutos rojos, Limonada natural, Agua, Postre de la casa, Tabla vegetariana sin lotes, Vino caliente navideño de temporada Navidad y Sangría de verano fuera de temporada) con lotes de distintas fechas, incluido uno vencido. 12 mesas. Usuarios: `admin`, `camila` (cajero), `laura` y `andres` (meseros), `jorge` (preparación); contraseña `<usuario>123`. Algunos pedidos en distintos estados y tres facturas del día.
