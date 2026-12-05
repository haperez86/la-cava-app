# Auditoría del flujo operativo: Menú, Inventario, Pedidos, Cuentas, Caja y Arqueo

Fecha: 2026-12-01. Rama: `feat/lcv-inventario-fase1-historial`. Alcance: solo diagnóstico, sin cambios de código.
Entorno: `localhost:4201` (backend local). Las pruebas que escriben datos se ejecutaron solo en la base local, con autorización del dueño.

Leyenda: **[C]** comprobado (código o prueba), **[H]** hipótesis, **[R]** recomendación.

## 1. Resumen ejecutivo

El flujo central es sólido: el descuento de inventario es transaccional con FEFO y trazabilidad por lote, el cobro es una sola transacción con bloqueo pesimista y el efectivo esperado del arqueo se calcula correctamente sin mezclar pagos digitales. No hay hallazgos críticos.

Hay **dos riesgos de concurrencia comprobados**, **tres brechas de negocio** (Nequi/Daviplata, pagos parciales, historial y observaciones de arqueo) y **una inconsistencia en el formulario del Menú** (Stock mínimo y Unidad de control).

Evaluación para producción: **apto con reservas**. Condiciones: corregir la carrera cobro-pedido, definir medios de pago y exponer el historial de turnos.

## 2. Flujo real

```
Menú → Pedido (PENDING) ── descuenta inventario aquí (OrderService.create → InventoryService.consume, FEFO)
        │   IN_PREPARATION → READY → DELIVERED (opcionales; no tocan inventario)
        ▼
Cuenta (dining_table tab) = suma de pedidos abiertos, calculada al leer (sin saldo almacenado)
        ▼
BillingService.pay()  — una transacción
   1. bloquea el turno de caja (409 NO_OPEN si no hay)
   2. bloquea los pedidos abiertos de la cuenta (409 NO_ORDERS si no hay)
   3. valida medio de pago
   4. inserta factura LC-AAAA-NNNNN y líneas
   5. pedidos → CLOSED; cuenta → cerrada
        ▼
Caja: el cobro NO crea CashMovement; el efectivo esperado = base + Σ facturas CASH + IN − OUT
        ▼
Arqueo (mismo CashService): conteo → conciliación datáfono/transferencia → cierre
```

Cancelación: solo desde `PENDING`; devuelve stock a los lotes originales (`order_item_lot`) con movimiento `ORDER_CANCEL_RETURN`.

## 3. Entidades principales

`dining_table(tab)` 1—N `customer_order` 1—N `order_item` · `order_item` 1—N `order_item_lot` N—1 `stock_lot` · `customer_order.bill_id` → `bill` 1—N `bill_line` · `bill` → `cash_session` 1—N `cash_movement`, `cash_count`, `cash_reconciliation(sesión, medio)`. No hay FK de `cash_movement` ni `cash_count` hacia `bill`. Menú e Inventario comparten la tabla `product`; `stock_lot` y `stock_movement` enlazan por `product_id` con FK.

## 4. Estado por módulo

**Menú.** El producto del Menú es el producto de inventario (no hay entidad separada). `minStock` no interviene en disponibilidad ni en pedidos; solo alimenta el estado `LOW`, el filtro y orden de Inventario, el CSV y una etiqueta visual del Menú.

**Pedidos.** Máquina de estados en `OrderStateMachine.java:26-36`: PENDING → IN_PREPARATION, READY, CANCELLED, CLOSED; IN_PREPARATION → READY, CLOSED; READY → DELIVERED, CLOSED; DELIVERED → CLOSED. El precio se congela al crear. El total no se guarda: se suma de los ítems (`OrderViews.java:98`). Un pedido PENDING puede cobrarse sin entregarse; el frontend solo avisa.

**Cuentas.** Apertura por `POST /tables/tabs`; cierre solo al cobrar. No hay abonos ni pagos parciales. Cancelar un pedido de una cuenta con varios solo afecta a ese; el total se recalcula al leer.

**Caja.** Apertura con base > 0 (solo ADMIN). Movimientos IN/OUT inmutables con concepto y usuario. Sin turno abierto, cobrar y registrar movimientos responden 409.

**Arqueo.** Es el mismo `CashService` (`saveCount`, `close`). Conteo por 11 denominaciones, resultado EXACT/SHORT/OVER, conciliación solo para datáfono y transferencias. Se puede guardar el conteo sin cerrar.

## 5. Pruebas ejecutadas en local

| Caso | Resultado |
|---|---|
| Pedido en cuenta nueva; varios pedidos | 201; stock 27 → 24 |
| Cobro en efectivo | Factura emitida, vueltas $4.000 |
| Efectivo menor al total; CARD sin aprobación; TRANSFER sin referencia | 422 |
| Medio `NEQUI` | 400 (no existe) |
| Cobro duplicado simultáneo | 201 + 409; caja sube una sola vez ($26.000) |
| Cobrar de nuevo / pedido sobre cuenta cobrada / cancelar pedido cerrado | 409 |
| Cancelación doble simultánea | 200 + 409; stock devuelto una sola vez (24 → 25) |
| Egreso mayor al esperado | 422 |
| Arqueo exacto / faltante / sobrante | EXACT 0 / SHORT −1.000 / OVER +3.000 |
| Datáfono reportado menor al esperado | CARD SHORT −6.000; transferencias aparte |
| Cierre de caja con conteo exacto; cierre repetido | CLOSED/EXACT; 409 |
| Cobrar y registrar movimiento con caja cerrada | 409 |
| Carrera cobro vs. nuevo pedido | **201 y 201** (ver H1) |
| Dos creaciones idénticas simultáneas | **dos pedidos y doble descuento** (ver H2) |
| Misma referencia de transferencia en dos facturas | Ambas aceptadas |
| `GET /cash/sessions`, `GET /cash/history` | 405, 404 |

Datos de prueba que quedaron en la base local: cuentas `ZZ-AUDIT-*`, 8 pedidos, 5 facturas, un pedido huérfano en PENDING y un turno de caja nuevo abierto con base $200.000.

## 6. Hallazgos por severidad

### Alto
- **H1. Carrera cobro vs. nuevo pedido [C].** Si se cobra una cuenta mientras se crea un pedido en ella, ambos terminan en 201 y el pedido queda `PENDING` sobre una cuenta ya facturada, con stock descontado y visible como cuenta por cobrar. Causa probable: `OrderService.create` lee la cuenta sin bloqueo (`:133-148`) y `pay` cierra el tab sin bloqueo ni `@Version` sobre `dining_table`.
- **H3. Nequi y Daviplata no existen [C].** Solo `CASH`, `TRANSFER`, `CARD` en backend, frontend, docs y migraciones. Hoy se registrarían como transferencia sin distinguirse.
- **H4. Sin pagos parciales ni abonos [C].** `BillingService.validate` exige `received >= total`.
- **H5. Sin historial de turnos ni observaciones de arqueo [C].** Solo existe el CSV de reportes; ningún campo de observaciones en caja, conteo o conciliación.
- **H6. Unidad de control vacía al editar [C].** La BD y el listado guardan `UNIDAD`; el select ofrece `Unidad`, `Paquete`, `Botella`… (`product-form.ts:67`). Al editar un producto sembrado hay que reelegir la unidad para guardar.

### Medio
- **H2. Sin idempotencia en crear pedido ni en cobrar [C].** Doble envío = dos pedidos y doble descuento de stock.
- `minStock` es obligatorio en UI y docs, opcional en API (D30); default 5 en UI y 0 en API.
- El cierre no revisa cuentas abiertas; pueden pasar al siguiente turno sin alerta.
- `close` recalcula el esperado en vivo; un cobro entre el conteo y el cierre cambia el resultado que vio la cajera.
- Un pedido PENDING se puede cobrar sin entregar; solo hay aviso en el frontend.
- La cancelación devuelve a un lote vencido sin sumar a la existencia visible (`InventoryService.java:325`); confirmar la regla con el negocio.
- `Bill.@Version` no protege nada (campos no actualizables); la protección real es el bloqueo pesimista.

### Bajo
- `transfer_reference` y `approval_code` no son únicos.
- `nextval` puede dejar huecos en la numeración de facturas.
- `returnToLots` no tiene guarda propia; depende de que `cancel` solo pase una vez.
- Producto de prueba "Prueba T5 Validacion" ($1.000) en la carta local.
- `backend/target` desactualizado causó el error `missing column [min_stock]` en una verificación previa (`./mvnw clean verify`).

### Sin observaciones
Descuento transaccional con FEFO y trazabilidad por lote; reversión por cancelación; cobro en una transacción; cobro duplicado concurrente; cancelación doble concurrente; separación efectivo/digital; inmutabilidad de movimientos; cierre y reapertura de turno.

## 7. Plan de correcciones priorizado

1. **Carrera cobro-pedido (H1).** Bloquear la cuenta (`dining_table`) en `OrderService.create` y en `BillingService.pay` en el mismo orden, o validar bajo bloqueo que la cuenta siga abierta. Prueba de concurrencia que reproduzca el caso.
2. **Idempotencia (H2).** Clave `Idempotency-Key` en `POST /orders` y `POST /billing/tables/{id}/pay`; el frontend la genera por intento.
3. **Medios de pago (H3).** Decisión de negocio: ¿Nequi y Daviplata como medios propios o como subtipos de transferencia? Si son propios, migración + conciliación por medio.
4. **Arqueo (H5).** Observaciones y endpoint de historial de turnos cerrados con su pantalla.
5. **Cierre.** Alertar o bloquear con cuentas abiertas; congelar el esperado al guardar el conteo o avisar si cambió.
6. **Menú (H6 y Stock mínimo).** Normalizar la unidad; retirar `minStock` del formulario del Menú y decidir el destino de `LOW`, filtro, orden y CSV, con migración nueva y decisión en `docs/05-decisiones.md`. Cuidado con el cruce con la «Fase de Recetas y Descuento de Insumos» (`odd/tasks/recetas-descuento-insumos.md`, P6).
7. **Pagos parciales (H4).** Solo si el negocio los pide.

## 8. Archivos y métodos clave

Backend (`backend/src/main/java/co/lacava/gestion/`):
- `orders/application/OrderService.java`: `create` 127, `cancel` 197, `start` 224, `ready` 234, `deliver` 258, `lockOpenOrders` 292, `closeOrders` 303.
- `orders/domain/OrderStateMachine.java`: `canTransition` 42, `transition` 56.
- `inventory/application/InventoryService.java`: `consume` 209, `consumeLocked` 226, `returnToLots` 308, `availableByProduct` 178.
- `billing/application/BillingService.java`: `pay` 121, `validate` 245, `billNumber` 235.
- `cash/application/CashService.java`: `open` 97, `addMovement` 126, `saveCount` 150, `close` 193, `expectedCash` 229.
- `menu/application/ProductService.java`: `create` 106, `apply` 187. `menu/domain/Product.java`: `minStock` 43.
- `inventory/application/InventoryState.java:31` (estado `LOW`).
- Migraciones: `V3`, `V5`, `V7`, `V8`, `V11`, `V12`, `V13` en `backend/src/main/resources/db/migration/`.

Frontend (`frontend/src/app/features/`):
- `menu/product-form.ts` (validadores, `CONTROL_UNITS` 67), `menu/menu-page.ts` (etiqueta LOW 123).
- `orders/order-dialog.ts`, `orders/cancel-order-dialog.ts`, `orders/orders.service.ts`.
- `billing/pay-dialog.ts`, `billing/open-accounts.ts`.
- `cash/arqueo-page.ts`, `cash/cash-count.ts`, `cash/close-dialog.ts`, `cash/cash.service.ts`.

## 9. Pendientes de validación

- Revisión detallada de `TableService`, `ProductController` y del seeder.
- Lectura de la prueba de concurrencia existente en `BillingIntegrationTest`.
- Pantallas que requieren registrar una operación en un entorno de pruebas: diálogo de cobro con medios de pago, formulario de apertura de caja y cierre desde la UI (se probaron por API).
- Regla de negocio sobre devolución a lotes vencidos.
