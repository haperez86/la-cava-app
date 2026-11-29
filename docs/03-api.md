
HU-17 (D46), cobro. `OpenAccount`: `{tableId, tableNumber, items:[{productId, productName, unitPrice, quantity, subtotal}], total, orderCount, undeliveredOrders}` (ítems consolidados por producto y precio de los pedidos `PENDING`, `IN_PREPARATION`, `READY` y `DELIVERED`; `undeliveredOrders` = los no `DELIVERED`, "N sin entregar"); solo mesas con cuenta abierta, por número de mesa. `POST /billing/tables/{tableId}/pay` → 201 `Bill`: `{id, number: "LC-AAAA-00001", tableId, tableNumber, paymentMethod, approvalCode, transferReference, receivedAmount, changeAmount, total, customerName, customerDoc, customerEmail, cashierName, createdAt, lines:[{productId, productName, unitPrice, quantity, subtotal}]}`; `receivedAmount` y `changeAmount` solo en `CASH`. Una transacción: la factura (si la cuenta es de cliente, `TAB`, se marca `closed_at` y deja de listarse, HU-35), los pedidos abiertos de la mesa a `CLOSED` (con `closed_at` y `bill_id`) y la mesa vuelve a `FREE`; se publica `order-changed` por pedido tras el commit. 409 sin turno abierto ("No hay un turno de caja abierto."), mesa sin pedidos abiertos o ya cobrada por otro; 422 con `errors[]` por campo: `CASH` con `receivedAmount` ausente o menor que el total, `CARD` sin `approvalCode`, `TRANSFER` sin `transferReference` (HU-32, D55; máximo 40 caracteres, se guarda recortada y se imprime en la factura; con otros medios se ignora), montos con más de 2 decimales, `customerEmail` mal formado o textos demasiado largos (HU-33: `approvalCode` máximo 40 caracteres, `customerDoc` máximo 20, `customerName` máximo 80; migración V10 ensancha `bill.approval_code` a 40); `paymentMethod` ausente → 400. M y P → 403.
# 03 · Contrato de la API — La Cava

Base `/api/v1`. JSON. `Authorization: Bearer <jwt>` salvo login y health. Errores `ProblemDetail` con `detail` en español y `errors[]` en validaciones. Listados paginados `?page&size&sort`.
Roles: **A** Administrador · **C** Cajero · **M** Mesero · **P** Preparación.

## Sistema
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/health` | público | `{status, db}`; 200 con `UP` si la base responde, 503 con `db: DOWN` si no |

## Auth
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| POST | `/auth/login` | público | `{username, password}` → `{token, expiresAt, user:{id, fullName, role}}` |
| GET | `/auth/me` | todos | |

## Menú
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/products` | todos | Filtros `q`, `categoryId`, `state` (`ON_MENU`, `OUT_OF_STOCK`, `SEASONAL`, `OUT_OF_SEASON`, `INACTIVE`). Cada producto trae `available` (vigente), `orderable` (bool) y `blockReason` |
| POST | `/products` | A | `{name, categoryId, price, description, icon, minStock, seasonName?, seasonUntil?, initialLot?:{quantity, expiresOn}}` |
| PUT | `/products/{id}` | A | Mismo cuerpo que el alta, sin `initialLot`. `categoryId` obligatorio; inexistente → 422 "La categoría no existe." (D57) |
| PATCH | `/products/{id}/active` | A | `{active}` |
| GET | `/categories` | todos | `[{id, name}]` ordenado por nombre |
| POST | `/categories` | A | `{name}` → 201 `{id, name}`. Nombre obligatorio, recortado, máx. 40; duplicado sin distinguir mayúsculas → 409 "Ya existe una categoría con ese nombre." (D57) |
| PUT | `/categories/{id}` | A | `{name}` → `{id, name}`. Mismas reglas; inexistente → 404 |
| DELETE | `/categories/{id}` | A | 204. Con productos asociados → 409 "No se puede eliminar la categoría porque tiene productos asociados. Cambia la categoría de esos productos y vuelve a intentarlo."; inexistente → 404 |

Respuesta de producto: `{id, name, categoryId, categoryName, price, description, icon, minStock, active, seasonName, seasonUntil, available}`; `GET /products` devuelve `{content, page, size, totalElements, totalPages}` (`page` desde 0; `sort` admite `name`, `price`, `minStock`, `createdAt`). Desde HU-03 cada producto trae además `state` (`ON_MENU`, `OUT_OF_STOCK`, `OUT_OF_SEASON`, `INACTIVE`), `orderable` y `blockReason` ("Retirado de la carta", "Fuera de temporada", "Agotado" o `null`); el filtro `state` admite también `SEASONAL` y un valor inválido → 400 (D31). Nombre duplicado → 409 "Ya existe un producto con ese nombre.".

## Inventario
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/inventory` | A | Productos con vigente, mínimo, próximo vencimiento, unidades vencidas y estado. Filtros `q`, `categoryId`, `state` (`AVAILABLE`, `LOW`, `OUT`, `EXPIRING`, `HAS_EXPIRED`, `OUT_OF_SEASON`), `season` |
| GET | `/inventory/summary` | A | Contadores: agotados, stock bajo, por vencer, unidades vencidas, y temporadas para el filtro |
| GET | `/products/{id}/lots` | A | Lotes con estado (vigente, vence pronto, vencido, consumido) |
| POST | `/inventory/lots` | A | `{productId, quantity, expiresOn, seasonName?}` → crea el lote y el movimiento `LOT_IN` |
| GET | `/inventory/output-types` | A | Tipos de salida por nombre; `?active=true` solo los activos (lo que lista "Registrar salida") → `[{id, name, active}]` |
| POST | `/inventory/output-types` | A | `{name}` → 201 `{id, name, active}` (activo) |
| PUT | `/inventory/output-types/{id}` | A | `{name}` → renombra |
| PATCH | `/inventory/output-types/{id}/active` | A | `{active}` → activa o desactiva |
| DELETE | `/inventory/output-types/{id}` | A | 204; con movimientos → 409 (solo se desactiva) |
| POST | `/inventory/outputs` | A | `{productId, quantity, outputTypeId, note}` → consumo FEFO |
| POST | `/inventory/expired/write-off` | A | Da de baja todo lo vencido → `{lots, units}` |
| GET | `/inventory/movements` | A | Filtros `productId`, `from`, `to`; paginado |

Lote (`LotResponse`): `{id, productId, productName, quantityReceived, quantityAvailable, expiresOn, seasonName, receivedAt, status}`; `status` = `CONSUMED` (cantidad 0) → `EXPIRED` (vencido con cantidad) → `EXPIRING` (vence en ≤ 3 días) → `ACTIVE`. `POST /inventory/lots` responde 201 con el lote; `seasonName` vacío o nulo toma la temporada del producto; validación → 400 `errors[]` (`productId`, `quantity`, `expiresOn`, `seasonName`); producto inexistente → 404 (D32).
Tipo de salida (HU-25, D53, D58): `{id, name, active}`; `name` obligatorio (trim, ≤ 40, único sin distinguir mayúsculas: duplicado → 409; vacío o largo → 400 `errors[]`); id inexistente → 404; `DELETE` de un tipo con movimientos → 409. Todo solo A (otros roles 403, sin token 401). Hay 4 sembrados por la migración: Merma, Producto dañado, Consumo interno y Ajuste.
Salida (`POST /inventory/outputs`): `{productId, quantity, outputTypeId, note}` con `outputTypeId` de un tipo **activo** (ausente → 400 en `outputTypeId`; inexistente o inactivo → 422) y `note` obligatoria (≤ 140) → `{productId, productName, type, outputTypeId, outputTypeName, quantity, consumed:[{lotId, expiresOn, quantity}], available}`, con `type` = `MANUAL_OUT`; cantidad mayor que la vigente → 400 en `quantity` ("Solo hay N disponibles."). Baja de vencidos → `{lots, units}`. Cualquier cantidad decimal en un campo entero → 400 en ese campo (D33).
Fila de inventario (`GET /inventory`, paginado): `{productId, name, icon, categoryId, categoryName, seasonName, seasonUntil, available, minStock, nextExpiresOn, daysToExpiry, expiredUnits, state, hasExpired}`; solo productos activos; `sort` admite `name`, `available`, `minStock`. Resumen (`GET /inventory/summary`): `{outOfStock, lowStock, expiring, expiredUnits, seasons}`. Movimiento (`GET /inventory/movements`, paginado, más reciente primero): `{id, createdAt, productId, productName, lotId, type, outputTypeName, quantity, note, orderId, userName}` (`outputTypeName` es el nombre del tipo de salida, o `null` si el movimiento no es una salida manual); `from`/`to` son fechas de Bogotá inclusivas y `from` > `to` → 400 en `from` (D34).

## Mesas
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/tables` | A, C, M | Mesas con estado (`FREE`/`OCCUPIED`), etapa (`READY`, `IN_PREPARATION`, `PENDING`, `SERVED`), número de pedidos, total y último mesero |
| POST | `/tables/resolve` | M, A, C | `{code}` (contenido del QR) o `{number, pin}` → mesa con su cuenta abierta. 404 si el código es inválido o la mesa está inactiva |
| GET | `/tables/{id}/account` | A, C, M | Pedidos abiertos (`PENDING` a `DELIVERED`) con ítems y total. HU-40: el mesero solo la lee para cuentas de cliente (la misma lista de `GET /tables/tabs`, solo lectura, para ver sus pedidos entregados); en una mesa fija sigue siendo 403 (vía `resolve`) |
| POST | `/tables` | A | `{number}` |
| PATCH | `/tables/{id}/active` | A | |
| POST | `/tables/{id}/rotate-token` | A | Invalida el QR anterior |
| GET | `/tables/qr-sheet` | A | Datos para imprimir los QR: `[{number, code, pin}]` (el frontend dibuja los QR) |
| POST | `/tables/tabs` | A, C, M | HU-35: abre una cuenta de cliente sin QR (D61). `{customerName}` obligatorio, recortado, 1 a 80 caracteres (vacío, blank o más largo → 422 con `errors[{field:"customerName"}]`) → 201 `{id, customerName, ticketNumber, openOrders, total, stage, waiterName}` con el siguiente ticket (secuencia continua) |
| GET | `/tables/tabs` | A, C, M | HU-35: cuentas de cliente abiertas (sin cobrar), por ticket, con `openOrders`, `total`, `stage` y `waiterName` (último mesero) |

`GET /tables` y la hoja de QR solo incluyen mesas fijas (`TABLE`); las cuentas de cliente (D61) salen por `GET /tables/tabs` (HU-35). En las vistas que exponen `tableNumber` entero, las cuentas de cliente llevan 0.

Mesa: `{id, number, active, status, stage, openOrders, total, waiterName}`; `status` = `FREE`/`OCCUPIED` según haya pedidos abiertos (`PENDING`, `IN_PREPARATION`, `READY`, `DELIVERED`); `stage` = la etapa más urgente (`READY` > `IN_PREPARATION` > `PENDING` > `SERVED`, todos entregados) o `null`; `waiterName` = mesero del pedido abierto más reciente (HU-09). `POST /tables`: número entero > 0 (400 `errors[]`), repetido → 409 "Ya existe una mesa con ese número.". `resolve` con `{code}` o `{number, pin}` (PIN como texto de 4 dígitos) → `{id, number, account:{orders, total}}`; cualquier código, PIN o mesa inválidos o inactivos → 404 "Código de mesa inválido"; sin datos → 400. `qr-sheet` solo trae mesas activas. `resolve` devuelve además `tablePass` y `passExpiresAt` (comprobante de mesa de 4 h, D37); `account.orders` son los pedidos abiertos de la mesa con el formato de `OrderResponse`.

## Pedidos
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| POST | `/orders` | M, C, A | `{tableId, waiterId?, items:[{productId, quantity, note?}], note?, tableCode?}`. Mesero: `waiterId` se ignora (es él) y `tableCode` del QR es **obligatorio** en mesas fijas; en una cuenta de cliente (`TAB`, HU-35) no se envía. Una cuenta de cliente cobrada → 409 "La cuenta ya fue cobrada." 422 por existencia insuficiente o producto no disponible |
| GET | `/orders` | A, C | Filtros `status`, `q` (número, mesa o mesero), fechas; paginado |
| GET | `/orders/summary` | A, C | Contadores `{all, PENDING, IN_PREPARATION, READY, DELIVERED, CLOSED, CANCELLED}` con los mismos `q`/`from`/`to`, ignorando `status` (D39) |
| GET | `/orders/mine` | M | Pedidos propios no entregados (`PENDING`, `IN_PREPARATION`, `READY`): arreglo de `OrderResponse`, del más antiguo al más reciente (HU-14, D42) |
| GET | `/orders/{id}` | todos | El mesero solo los suyos |
| POST | `/orders/{id}/start` | P, A | `PENDING → IN_PREPARATION`; guarda `startedAt`; devuelve el `OrderResponse` (HU-12, D40) |
| POST | `/orders/{id}/ready` | M (propio), P, A | `PENDING → READY` (o `IN_PREPARATION → READY` en pedidos históricos); guarda `readyAt`; emite `order-changed`; devuelve el `OrderResponse`. Ya no crea aviso al mesero. Ajeno para el mesero → 404 (como `deliver`); otro estado → 409 (HU-36, D63; antes solo P, A y con aviso, HU-14) |
| POST | `/orders/{id}/notify-again` | P, A | Solo en `READY` (otro estado → 409): crea un aviso nuevo igual y lo envía al mesero; 204 sin cuerpo (HU-14, D42) |
| POST | `/orders/{id}/deliver` | M (propio), A | `READY → DELIVERED`; guarda `delivered_at`, marca leídos sus avisos y emite `order-changed`; devuelve el `OrderResponse`. Ajeno para el mesero → 404; fuera de `READY` → 409 (HU-14, D42) |
| POST | `/orders/{id}/cancel` | A, C | `{reason}`; solo `PENDING`; devuelve el stock a sus lotes |
| GET | `/kitchen/board` | P, A | Pedidos `PENDING`, `IN_PREPARATION` y `READY` con ítems: arreglo de `OrderResponse`, sin paginar (D40) |

Pedido (`OrderResponse`): `{id, tableId, tableNumber, waiterId, waiterName, status, note, createdAt, items:[{id, productId, productName, unitPrice, quantity, note, subtotal}], total, cancelReason, cancelledAt, startedAt, readyAt}` (`cancelReason` y `cancelledAt` solo con valor si está `CANCELLED`; `startedAt` y `readyAt` son `null` hasta que el pedido pasa a `IN_PREPARATION` y `READY`). `GET /kitchen/board` devuelve un arreglo de `OrderResponse` ordenado por estado (`PENDING` → `IN_PREPARATION` → `READY`) y, dentro de cada estado, del más antiguo al más reciente; `POST /orders/{id}/start` y `/ready` (P, A): transición inválida o doble clic (p. ej. `start` sobre un pedido ya iniciado) o conflicto de `@Version` → 409, inexistente → 404, mesero/cajero → 403 (HU-12, D40). `GET /orders`: más reciente primero; `q` numérico busca por número de pedido o de mesa, de texto por nombre del mesero; `from`/`to` en hora de Bogotá; `status` inválido o `from` > `to` → 400. `POST /orders/{id}/cancel`: `{reason}` de 1 a 120 caracteres sin espacios sobrantes (400 en `reason`); fuera de `PENDING` → 409 "Solo se puede cancelar un pedido pendiente."; inexistente → 404; devuelve el `OrderResponse` cancelado (D39). En `POST /orders` el mesero envía `tableCode` = `tablePass` de `resolve`; si falta, es de otra mesa o de otro mesero, venció, se regeneró el QR o la mesa está inactiva → 403 "Escanea de nuevo el QR de la mesa.". Cajero/Admin: `waiterId` de un mesero activo (400 si no); mesa inexistente → 404, inactiva → 422. Notas: ítem ≤ 80, general ≤ 140; cantidad entera de 1 a 999 por ítem. Producto inexistente → 404. Existencia insuficiente o producto no disponible → 422 con `productId`, `productName`, `available` (y `reason` si no está disponible); no se guarda nada. `GET /orders/{id}`: un pedido ajeno para el mesero → 404 (D38).

## Notificaciones (tiempo real)
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| POST | `/notifications/stream-ticket` | todos | → `{ticket}` de un solo uso y 60 s de vigencia (porque `EventSource` no envía el header Authorization) |
| GET | `/notifications/stream?ticket=…` | todos | `text/event-stream`. Eventos: `notification` (aviso para el usuario), `order-changed` (`{orderId, tableId, status}`, para refrescar vistas) y `heartbeat` cada 25 s |
| GET | `/notifications/unread` | todos | Avisos no leídos del usuario autenticado, del más antiguo al más reciente: arreglo de `{id, type, orderId, tableNumber, message, createdAt, readAt}` |
| POST | `/notifications/{id}/read` | todos | Marca leído un aviso propio; ajeno o inexistente → 404; uno ya leído no falla (200 sin cuerpo) |

HU-13 (D41): ticket aleatorio de un solo uso; un ticket vencido, reutilizado, inexistente o de un usuario inactivo → 401 `ProblemDetail`. El stream envía un comentario `:connected` al abrir y `order-changed` a todos los conectados solo después del commit (crear, iniciar, marcar listo y cancelar).
HU-38 (aviso al Cajero): al entregar el último pedido abierto de una cuenta (`POST /orders/{id}/deliver`; ningún otro en `PENDING`, `IN_PREPARATION` ni `READY`), el backend guarda un aviso por cada Cajero y Administrador activo con el mensaje "Cuenta lista para cobrar · <nombre> (ticket N)" ("… · Mesa N" en una mesa fija) y lo envía por SSE `notification` tras el commit solo a esos usuarios. Los avisos van dirigidos por usuario, como los demás (no por rol). No hay tipo propio porque `ck_notification_type` solo admite dos valores y no se crean migraciones: se guarda como `ORDER_READY` con `orderId` = el último pedido entregado (a Cajero y Administrador solo les llega este aviso). Se marca leído al cobrar la cuenta (`closeOrders` lee los avisos de los pedidos cobrados). HU-40 CA1: no hay evento SSE nuevo; el frontend vuelve a pedir `GET /notifications/unread` al recibir `order-changed` con `status` `CLOSED`. Los textos "Pedido #N listo" y "Nuevo pedido #N" usan "<nombre> (ticket N)" en cuentas de cliente. Abrir una cuenta (`POST /tables/tabs`) emite `order-changed` con `{orderId: null, tableId, status: null}` tras el commit para refrescar Cuentas, Caja y Dashboard. `OrderView` suma `accountLabel` ("Mesa N" o "Nombre · Ticket N").

HU-14 (D42; desde HU-36 `ready` ya no crea aviso): `notify-again` guarda en `notification` un aviso `ORDER_READY` con el mensaje "Pedido #N listo · Mesa M" y, tras el commit, lo envía como evento SSE `notification` solo a las conexiones del mesero del pedido. Forma del aviso (evento y `unread`): `{id, type: "ORDER_READY"|"ORDER_CREATED", orderId, tableNumber, message, createdAt, readAt}` (`readAt` es `null` hasta que se lee). Los avisos `ORDER_CREATED` a Preparación se describen en HU-15.
HU-15 (D43): `POST /orders` guarda, en la misma transacción, un aviso `ORDER_CREATED` con el mensaje "Nuevo pedido #N · Mesa M" para cada usuario activo con rol `KITCHEN` y, tras el commit, lo envía como evento `notification` solo a sus conexiones; un pedido rechazado (422 u otro error) no crea avisos ni emite. Se marcan leídos con `POST /notifications/{id}/read` (sin endpoint nuevo).

Al reconectar, el cliente pide un ticket nuevo y vuelve a consultar `unread` y los datos de la vista.

## Caja y facturación
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/cash/current` | A, C | Turno abierto con resumen o 204 |
| POST | `/cash/sessions` | A | `{openingAmount}` |
| POST | `/cash/current/movements` | A | `{type, amount, reason}` |
| PUT | `/cash/current/count` | A | `{counts:[{denomination, quantity}], cardReported?, transferReported?}` |
| POST | `/cash/current/close` | A | |
| GET | `/cash/sessions/{id}/reconciliations/{method}/bills` | A | Facturas del turno de `TRANSFER` o `CARD` (HU-32): `{content:[{number, createdAt, tableNumber, accountLabel, total, approvalCode, transferReference}], page, size, totalElements, totalPages}`; `page`, `size` (máx. 100); la más reciente primero |
| GET | `/billing/open-accounts` | A, C | Mesas y cuentas de cliente con cuenta abierta: ítems consolidados, total y pedidos no entregados. Campos opcionales nuevos (HU-35): `customerName` y `ticketNumber`, solo en cuentas de cliente (`tableNumber` es 0 en ellas). Orden: mesas por número y luego cuentas por ticket |
| POST | `/billing/tables/{tableId}/pay` | A, C | `{paymentMethod, receivedAmount?, approvalCode?, transferReference?, customerName?, customerDoc?, customerEmail?}` → factura completa (misma forma que el detalle, con `waiterNames` y `business`). 409 sin caja abierta o sin saldo; 422 por validaciones |
| GET | `/billing/bills` | A, C | Filtros `from`, `to` (`YYYY-MM-DD`, inclusivos, hora de Bogotá); por defecto hoy; `from` > `to` → 400. Lista `[{number, tableNumber, accountLabel, paymentMethod, total, cashierName, customerName, createdAt}]`, la más reciente primero (D47) |
| GET | `/billing/bills/{number}` | A, C | Detalle para imprimir: `{id, number, tableId, tableNumber, paymentMethod, approvalCode, transferReference, receivedAmount, changeAmount, total, customerName, customerDoc, customerEmail, cashierName, createdAt, accountLabel, lines[{productId, productName, unitPrice, quantity, subtotal}], waiterNames[], business{name, tagline, nit, address, phone}}`. 404 si no existe (D47) |

HU-16 (D44), turno de caja. `CashSessionResponse`: `{id, status: "OPEN"|"CLOSED", openingAmount, openedAt, openedByName, closedAt, closedByName, cashSales, cashIn, cashOut, expectedCash, countedCash, difference, result: "EXACT"|"SHORT"|"OVER"|null, counts:[{denomination, quantity, subtotal}], movements:[{id, type, typeLabel, amount, reason, userName, createdAt}]}`. `expectedCash` = `openingAmount` + `cashSales` + `cashIn` − `cashOut`; `cashSales` es la suma de las facturas `CASH` del turno (HU-17; transferencias y datáfono no cuentan). `countedCash`, `difference` y `result` son `null` mientras no haya conteo; `result` sale de `difference` = contado − esperado (0 → `EXACT` "Cuadre exacto", < 0 → `SHORT` "Faltante", > 0 → `OVER` "Sobrante"). Al cerrar se guardan `expectedCash`, `countedCash` y `difference`. HU-32 (D55) añade `reconciliations:[{paymentMethod: "TRANSFER"|"CARD", label, expected, reported, difference, result: "PENDING"|"EXACT"|"SHORT"|"OVER", billsCount}]` (siempre los dos medios, transferencias primero): `expected` = suma de las facturas del turno por medio; `reported` y `difference` son `null` mientras esté pendiente, salvo un medio sin facturas, que cuenta como 0 reportado ("Exacto"); con el turno cerrado se muestran los valores guardados. Lectura del turno (`GET /cash/current`) para A y C; apertura, movimientos, conteo y cierre solo A (D52; C, M y P → 403).
- `GET /cash/current` (A, C): 200 con el turno abierto o 204 sin cuerpo si no hay. El Cajero lo usa para saber si puede cobrar. Apertura, movimientos, conteo y cierre son solo del Administrador: el Cajero recibe 403 (HU-30, D52).
- `POST /cash/sessions` `{openingAmount}` → 201 con el turno. `openingAmount` obligatorio y > 0 (HU-31, D54: cero o negativo → 400 "La base inicial debe ser mayor que cero."), máximo 12 enteros y 2 decimales (400 en `openingAmount`; D45); ya hay un turno abierto → 409 "Ya hay un turno de caja abierto. Ciérralo antes de abrir otro.".
- `POST /cash/current/movements` `{type: "IN"|"OUT", amount, reason}` → 201 con el movimiento. `amount` > 0, máximo 12 enteros y 2 decimales (400 en `amount`; D45), y `reason` obligatorio de 1 a 120 caracteres (400 por campo); una salida mayor que el efectivo esperado → 422 "La salida supera el efectivo esperado en caja."; sin turno abierto → 409 "No hay un turno de caja abierto.".
- `PUT /cash/current/count` `{counts:[{denomination, quantity}]}` → 200 con el turno y `counts` completo (todas las denominaciones, las no enviadas en 0). Denominaciones válidas: 100000, 50000, 20000, 10000, 5000, 2000, 1000, 500, 200, 100 y 50; una desconocida, repetida o con `quantity` negativa (400 en `quantity` "La cantidad contada no puede ser negativa.", validada en el DTO y en el servicio) → 400; reemplaza el conteo anterior; sin turno abierto → 409.
- `PUT /cash/current/count` acepta además `cardReported` (datáfono) y `transferReported` (transferencias) en el mismo cuerpo (HU-32, D55): `null` o ausente = pendiente (borra lo guardado), negativo o con más de 12 enteros / 2 decimales → 400 en el campo.
- `GET /cash/sessions/{id}/reconciliations/{method}/bills` (A) → 200 página de facturas del turno del medio; turno inexistente → 404; medio distinto de `TRANSFER`/`CARD` → 400; C, M y P → 403.
- `POST /cash/current/close` → 200 con el turno `CLOSED`. Sin conteo guardado → 409 "Realiza el arqueo antes de cerrar el turno."; sin turno abierto → 409. La diferencia no bloquea el cierre, pero sí falta de reportado (HU-32): un medio con facturas en el turno y sin reportado → 409 "Registra el total reportado de Datáfono antes de cerrar el turno." ("Transferencias y Datáfono" si faltan ambos); las diferencias de datáfono y transferencias quedan guardadas por turno y medio.

## Informes
| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/reports/dashboard` | A, C | Indicadores del día, cuentas abiertas y actividad reciente; para A también el producto top del mes y las alertas |
| GET | `/reports/monthly?month=YYYY-MM` (o `from`/`to`) | A | Indicadores, top productos, medios de pago y detalle de cuentas |
| GET | `/reports/monthly.xlsx?month=YYYY-MM` (o `from`/`to`) | A | Excel con hojas Resumen, Top productos y Detalle |
| GET | `/reports/export/sales.csv` (`month` o `from`/`to`) | A | CSV de ventas: una fila por factura del periodo |
| GET | `/reports/export/inventory.csv` | A | CSV del inventario actual (foto del momento) |
| GET | `/reports/export/movements.csv` (`month` o `from`/`to`) | A | CSV de los movimientos de inventario del periodo |
| GET | `/reports/export/cash.csv` (`month` o `from`/`to`) | A | CSV de caja: una fila por turno con arqueo y conciliación |

`GET /reports/dashboard` (D48, D51; "hoy" y "mes" con el `Clock` en hora de Bogotá) → 200 con `{salesToday:{total, bills}, activeOrders:{count, ready}, openAccounts:{count, ready}, receivable:{total, accounts}, accounts:[{id, customerName, ticketNumber, openOrders, total, stage, waiterName}], activity:[{id, account, waiterName, createdAt, status, total}], admin?}`. HU-38 (D65): `openAccounts` = cuentas de cliente abiertas y cuántas tienen un pedido `READY`; `accounts` = las mismas de `GET /tables/tabs` (por ticket); `receivable.accounts` cuenta también las mesas fijas históricas con pedidos abiertos; `account` es "Mesa N" o "Nombre · Ticket N" (las claves `occupiedTables` y `tables` se retiraron); `activity` trae los últimos 6 pedidos, del más reciente al más antiguo y sin ítems. Ambos bloques viajan para A y C. `admin` solo viaja para A (para C la clave no existe): `{topProduct:{productId, name, units, value}|null, outOfStock, expiring, expired}`, con `topProduct` null si el mes no tiene ventas y `outOfStock` y `expiring` iguales a los de `GET /inventory/summary` y `expired` = productos con lotes vencidos (los de `GET /inventory?state=HAS_EXPIRED`, no unidades). M y P → 403. El frontend enlaza las alertas a `/inventario?state=OUT|EXPIRING|HAS_EXPIRED`, las cuentas a `/mesas` y la actividad a `/pedidos`.

`GET /reports/monthly` (D49; solo A) acepta `month=YYYY-MM` o el rango libre `from`/`to` (`YYYY-MM-DD` en hora de Bogotá, inclusivos; si vienen, reemplazan a `month`); sin parámetros = mes en curso según el `Clock`. 400 si `month` no es `YYYY-MM`, si falta uno de `from`/`to`, si `from` > `to` o si el rango pasa de 366 días. M, C y P → 403. Responde 200 con `{period:{month|null, from, to}, orders, consumption, collected, receivable, topProducts:[{productId, name, units, value}], paymentMethods:[{paymentMethod, bills, total}], bills:[{number, createdAt, tableNumber, accountLabel, cashierName, paymentMethod, total}]}`: `orders` = pedidos creados en el periodo que no están `CANCELLED`; `consumption` = su suma; `collected` = suma de las facturas emitidas en el periodo; `receivable` = suma de esos pedidos aún abiertos (`PENDING` a `DELIVERED`); `topProducts` = ítems de esos pedidos por producto, orden unidades, valor y nombre, máximo 10; `paymentMethods` = siempre los tres medios (`CASH`, `TRANSFER`, `CARD`), con cero si no hubo; `bills` = facturas del periodo de la más reciente a la más antigua (la reimpresión usa `GET /billing/bills/{number}`).

`GET /reports/monthly.xlsx` (mismos parámetros, errores y rol) → 200 `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` con `Content-Disposition: attachment; filename="informe-la-cava-YYYY-MM.xlsx"` (rango libre: `informe-la-cava-DESDE_HASTA.xlsx`) y las hojas "Resumen" (indicadores y medios de pago), "Top productos" y "Detalle"; los montos son celdas numéricas con formato de pesos.

`GET /reports/export/{sales|inventory|movements|cash}.csv` (HU-26, D60; solo A, otros roles 403, sin token 401) → 200 `text/csv;charset=UTF-8` con `Content-Disposition: attachment; filename="ventas-la-cava-DESDE_HASTA.csv"` (`movimientos-la-cava-…`, `caja-la-cava-…`; `inventario-la-cava-AAAA-MM-DD.csv`). Ventas, movimientos y caja aceptan `month` o `from`/`to` con las mismas reglas y errores 400 del informe mensual; el inventario no lleva parámetros. Formato para Excel: UTF-8 con BOM, separador `;`, fin de línea CRLF, celdas con `;`, comillas o saltos de línea entre comillas (`"` duplicada), textos que empiezan por `= + - @` con `'` delante, fechas `dd/MM/yyyy HH:mm` en Bogotá y montos con punto decimal y dos decimales, sin separador de miles. Columnas — ventas (HU-39: la columna "Mesa" pasa a "Cuenta", con "Mesa N" o "Nombre · Ticket N"; cambio de formato respecto a D60): Factura, Fecha, Cuenta, Mesero(s), Cajero, Cliente, Documento, Medio de pago, Referencia / aprobación, Total (sin detalle por ítem, de la más antigua a la más reciente); inventario: Producto, Categoría, Temporada, Temporada hasta, Disponible, Mínimo, Próximo vencimiento, Unidades vencidas, Estado; movimientos: Fecha, Producto, Lote, Tipo, Tipo de salida, Cantidad, Nota, Pedido, Usuario (más reciente primero); caja: una fila por turno abierto en el periodo con Turno, Estado, Apertura, Cierre, Abrió, Cerró, Base, Ventas en efectivo, Entradas, Salidas, Efectivo esperado, Efectivo contado, Diferencia, Resultado y, para Datáfono y Transferencias, esperado, reportado, diferencia y resultado (`Pendiente` si hay facturas y no se ha reportado).

## Usuarios
`POST /users` rechaza el rol `KITCHEN` con 422 `{errors:[{field:"role"}]}` (HU-38, D64; los usuarios existentes no se tocan). `GET /users`, `POST /users`, `PATCH /users/{id}/active`, `POST /users/{id}/password` — solo A. `GET /users/waiters` (A, C): meseros activos para asignar pedidos.

HU-39 (cuenta en facturas): `BillView` (cobro y `GET /billing/bills/{number}`), `BillSummary`, las filas de conciliación y de `bills` del informe suman `accountLabel` ("Mesa N" en mesa fija; "Nombre · Ticket N" en cuenta de cliente, armado con `AccountLabels`, la misma forma de `OrderView.accountLabel`), obtenido por join con `dining_table`. `tableNumber` se conserva (0 en cuentas de cliente). La tirilla de 80 mm imprime "Cuenta: Nombre · Ticket N" en cuentas de cliente y "Mesa: N" en mesas fijas; el Excel del informe cambia la columna "Mesa" por "Cuenta" con el mismo texto.
