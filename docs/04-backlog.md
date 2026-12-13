# 04 · Backlog — La Cava

Prefijo **LCV**. Implementar **en este orden**. Estado: `⬜ Pendiente` · `🔄 En curso` · `✅ Hecha` · `⛔ Bloqueada`.
Cada criterio de aceptación (CA) debe quedar cubierto por al menos una prueba automatizada.

---

## Épica 0 · Fundaciones

### LCV-HU-00 · Esqueleto del proyecto ✅
- Backend Spring Boot 4.1 / Java 21 con Flyway, JPA, Security, Validation y springdoc; `Clock` inyectable; perfiles `local` y `test`; `GET /api/v1/health`.
- Manejo global de errores con `ProblemDetail`.
- Frontend Angular 22 con layout de la demo (barra lateral en escritorio y navegación inferior en móvil), tokens de diseño, toasts y proxy `/api` (con buffering desactivado para SSE).
- **CA1** `./mvnw verify` y `npm test` pasan con PostgreSQL local.
- **CA2** El frontend muestra el layout y consume `/health`.
- **Desviaciones:** migración `V1__baseline.sql` sin tablas; JWT (oauth2-resource-server) diferido a HU-01; ícono de menú como glifo de texto y pantalla placeholder `/inicio`; toast `ready` y tokens `--gold-ink`, `--brand-sub`, `--brand-line`, `--side-width` añadidos. Pendientes menores del revisor para HU-01: prueba del 503 de health, estilos de `toast-container` con breakpoint/token, failsafe sobrante en `pom.xml`.

### LCV-HU-01 · Inicio de sesión y menú por rol ✅
- **CA1** Con credenciales válidas recibo el JWT y entro a la pantalla inicial de mi rol: A y C → Dashboard; M → Mis mesas; P → Comandas.
- **CA2** Credenciales inválidas o usuario inactivo → "Usuario o contraseña incorrectos".
- **CA3** Cada rol ve solo sus opciones (especificación §1) y las rutas ajenas lo redirigen a su pantalla inicial.
- **CA4** Endpoints fuera de su rol → 403.
- **Desviaciones:** migración nueva `V2__create_app_user.sql`; la respuesta de login y `/auth/me` no incluye `username` (según docs/03); el 403 de CA4 se prueba con un controller solo de pruebas porque aún no hay endpoints por rol; pantallas `/dashboard`, `/mesas` y `/preparacion` son placeholders. Pendientes menores: refrescar el rol con `/auth/me` al arrancar (HU-21) y mover `core/auth/testing.ts` a un helper solo de pruebas.

---

## Épica 1 · Menú

### LCV-HU-02 · Productos y categorías ✅
- **CA1** Creo y edito productos; un nombre duplicado → error; las categorías nuevas se crean al vuelo.
- **CA2** Temporada: si indico nombre de temporada, la fecha "disponible hasta" es obligatoria.
- **CA3** Activo o desactivo productos (retirar o volver a la carta).
- **CA4** Al crear puedo indicar un lote inicial (cantidad y vencimiento); si hay cantidad, el vencimiento es obligatorio y ≥ hoy.
- **Desviaciones:** migración V3 crea también `stock_lot` y `stock_movement` (D29); validación de temporada y lote en el servicio con el mismo 400 `errors[]`; una carrera de nombres duplicados responde el 409 genérico; pantalla `/menu` con tarjetas y formulario modal (hoja inferior en móvil). Sus pendientes menores se resolvieron en HU-03.

### LCV-HU-03 · Disponibilidad y filtros del menú ✅
- **CA1** `orderable` es verdadero solo si el producto está activo, en temporada y con existencia vigente > 0; si no, `blockReason` dice *Retirado de la carta*, *Fuera de temporada* o *Agotado*.
- **CA2** Filtros por texto, categoría y estado (En la carta, Agotados, De temporada, Fuera de temporada, Inactivos).
- **CA3** Con un `Clock` fijo: un producto cuya temporada terminó ayer aparece como *Fuera de temporada*.
- **Desviaciones:** prioridad de estados y alcance de *De temporada* según D31 (solapa con *En la carta*); `state` sin distinguir mayúsculas y vacío = sin filtro; *De temporada* y *Fuera de temporada* solo incluyen activos; todos los bloqueados usan la pill roja de la demo; la pantalla recarga la lista tras retirar o volver a la carta. Incluye los pendientes de HU-02 (seeder con `ZoneId` y una transacción por producto, `sort` anidado → 400, 409 genérico → toast, cantidad de lote entera). Pendientes menores: código estable en el ProblemDetail del 409 de nombre (hoy el frontend compara el texto); quitar el `items.update` optimista de `menu-page.ts`.

---

## Épica 2 · Inventario por lotes

### LCV-HU-04 · Entradas por lote ✅
- **CA1** Registro un lote con cantidad > 0, vencimiento ≥ hoy y temporada opcional (por defecto la del producto); se crea el movimiento `LOT_IN`.
- **CA2** La existencia vigente excluye los lotes vencidos.
- **Desviaciones:** `POST /inventory/lots` responde 400 `errors[]` (antes 422) para cantidad y vencimiento; temporada vacía o nula = la del producto, así que no se puede registrar un lote sin temporada para un producto que la tiene; pantalla `/inventario` con "Registrar entrada" y estado vacío (la tabla llega en HU-06); estilos de modal y encabezado copiados de `/menu`. Pendientes menores: selector de productos limitado a 100 (el filtro de inactivos se resolvió en HU-06); prueba de vencimiento = hoy en el cliente; unificar mensajes de validación cliente/servidor y las constantes de fecha de `ProductService`/`InventoryService`; mover estilos de modal y encabezado a globales (en inventario quedaron unificados en `_modal.scss` en HU-05).

### LCV-HU-05 · Consumo FEFO, salidas y baja de vencidos ✅
- **CA1** El consumo descuenta primero del lote que vence antes y puede repartirse entre varios lotes.
- **CA2** Una salida manual (merma, dañado, consumo interno, ajuste) exige observación y cantidad ≤ vigente.
- **CA3** "Dar de baja vencidos" deja en 0 los lotes vencidos y registra un movimiento por lote.
- **Desviaciones:** observación de salida ≤ 140 caracteres (columna de V3); validación de salidas en el servicio para devolver todos los errores juntos; rechazo global de decimales en enteros y de tipos incorrectos en el cuerpo (400 por campo); el botón "Dar de baja vencidos" va en el encabezado (la tarjeta de contadores llega en HU-06) con estilo primario; estilos de modal unificados en `features/inventory/_modal.scss`. Resuelve el pendiente de decimales de HU-04. Pendientes menores: estilo `.btn.danger` para acciones destructivas.

### LCV-HU-06 · Vista de inventario y alertas ✅
- **CA1** Contadores: agotados, stock bajo, por vencer (≤ 3 días) y unidades vencidas.
- **CA2** La tabla muestra temporada, vigente, mínimo, próximo vencimiento ("vence hoy", "vence mañana", "en N días"), unidades vencidas y estado.
- **CA3** Filtros por texto, categoría, estado y temporada.
- **CA4** El detalle de lotes y los movimientos recientes son visibles.
- **Desviaciones:** solo productos activos; estado de fila y conjuntos de filtro según D34 ("Por vencer" puede contar productos que muestran otro estado); el controller devuelve records de aplicación (no entidades); los selectores de producto filtran inactivos en el cliente; pills locales `.season` y `.neutral`; el detalle no tiene el botón "Registrar entrada" de la demo; el botón "Dar de baja vencidos" está en el encabezado y en la tarjeta de unidades vencidas. Incluye el pendiente de HU-04 de mostrar solo productos activos en los selectores. Pendientes menores: selectores limitados a 100 productos; DTOs propios en `api/` si se quiere el patrón `XResponse.from`.

---

## Épica 3 · Mesas y QR

### LCV-HU-07 · Mesas y códigos QR ✅
- **CA1** El administrador crea y desactiva mesas; cada mesa recibe un token HMAC y un PIN de 4 dígitos.
- **CA2** Hoja de QR imprimible (número de mesa, QR y PIN debajo).
- **CA3** Regenerar el token invalida el QR anterior (`resolve` del código viejo → 404).
- **Desviaciones:** `resolve` y la cuenta responden con pedidos vacíos hasta la Épica 4 (D35); `/tables/{id}/account` solo A y C (el mesero vía `resolve`); el PIN se compara como texto de 4 dígitos; V4 añade un `CHECK` del formato del PIN; se puede regenerar el QR de una mesa inactiva; la hoja de QR (A4, 6 por página) se imprime en blanco y negro; reutiliza el diálogo de confirmación y `_modal.scss` de inventario. Pendientes menores: mover `ConfirmDialog` y `_modal.scss` a `shared/`; prueba que decodifique el QR generado. (El límite de intentos de PIN y el aviso de build de `qrcode` se resolvieron en HU-08.)

### LCV-HU-08 · Escanear QR y abrir mesa (mesero) ✅
- **CA1** "Escanear QR de mesa" abre la cámara (`BarcodeDetector` o `@zxing/browser`) y, al leer un código válido, carga la mesa con su cuenta.
- **CA2** Sin cámara puedo escribir el número de mesa y el PIN.
- **CA3** Código inválido, PIN errado o mesa inactiva → "Código de mesa inválido".
- **CA4** En "Mis mesas" las mesas se ven pero **no** se pueden abrir tocándolas.
- **Desviaciones:** incluye D36 (límite de intentos de PIN) con un `AttemptLimiter` genérico que ahora también usa el login sin cambiar D27; durante el bloqueo se sigue comparando el PIN y se descarta, para no delatarlo por tiempo; si no hay cámara o se niega el permiso, el diálogo pasa solo al modo manual; textos de error de cámara propios; el botón "Asignar pedido" queda deshabilitado hasta HU-10; zxing se carga bajo demanda. Pendiente para HU-10: hoy ni el QR (el frontend no lo guarda) ni el PIN dejan un `tableCode` para crear pedidos (D13); hay que decidirlo al empezar HU-10. Pendiente menor: quitar `PinAttemptService.isLocked`, que no se usa.

### LCV-HU-09 · Estado de mesas ✅
- Estuvo ⛔ bloqueada hasta HU-10 (D35); se implementa en la rama de la Épica 4.
- **CA1** Cada mesa muestra Disponible/Ocupada y, si está ocupada, la etapa más urgente (Listo para recoger > En preparación > Pendiente > Servido) resaltada, junto con el número de pedidos, el total y el mesero.
- **CA2** La leyenda de estados es visible.
- **Desviaciones:** las respuestas de `POST`/`PATCH /tables` también traen el estado; total 0 en mesas libres; el mesero de la mesa es el del pedido abierto más reciente (desempate por id); la leyenda va en orden de urgencia; el cajero y el mesero solo ven mesas activas, y el administrador ve todas, con "Ver cuenta" habilitado mientras la mesa tenga pedidos abiertos; el mesero ve estado, total y mesero de todas las mesas (consulta, no opera); el cajero abre la cuenta de una mesa y crea pedidos con la mesa fija. Pendientes menores: `view()` al activar o regenerar calcula el resumen de todas las mesas; el filtro parametrizado de estados puede no usar el índice parcial; falta una prueba de que POST/PATCH devuelven los campos nuevos.

---

## Épica 4 · Pedidos

### LCV-HU-10 · Crear pedido ✅
- **CA1** El modal de pedido tiene búsqueda y pestañas de categoría que **sí filtran**, una lista compacta con −/+ y una **barra inferior fija** con unidades, total y "Enviar a preparación" (no hay que desplazarse para enviar).
- **CA2** Los productos no disponibles se ven deshabilitados con su motivo; no puedo superar la existencia vigente.
- **CA3** Observaciones por ítem y general.
- **CA4** El mesero crea pedidos solo con el `tableCode` del QR y queda asignado; el Cajero y el Administrador eligen mesa y mesero.
- **CA5** Al guardar se consumen los lotes (FEFO, con `order_item_lot`) y el pedido queda `PENDING`; si un producto no alcanza (p. ej. otra mesa lo pidió antes), 422 y no se guarda nada.
- **Desviaciones:** `tableCode` = comprobante de mesa firmado de 4 h (D37); Cajero/Admin con mesa inactiva → 422 y el mesero → 403; pedido ajeno para el mesero → 404; tope de 999 unidades por ítem; `stock_movement.order_id` sin FK; se adelantó `GET /users/waiters`; pantalla `/pedidos` con "Nuevo pedido" (el listado llega en HU-11); la cuenta del mesero se actualiza en el cliente tras crear el pedido; tras un 422 el modal ajusta la cantidad o deshabilita el producto. Incluye la corrección de la grilla de mesas en pantallas anchas (máximo 6 columnas). Pendientes menores: el modal carga una sola página de 100 productos; `TableAccount.orders` como `List<?>` deja el esquema OpenAPI impreciso. HU-09 se desbloquea con esta HU.

### LCV-HU-11 · Listado de pedidos y cancelación ✅
- **CA1** Listado con filtros por estado (con contadores) y búsqueda por número, mesa o mesero.
- **CA2** Cancelar (A, C) solo en `PENDING` y con motivo; las cantidades vuelven a sus lotes.
- **CA3** Transiciones inválidas → 409.
- **Desviaciones:** alcance según D39. Contadores en `GET /orders/summary` (una consulta `count` por estado); `q` numérico = número de pedido o de mesa, texto = mesero. Orden de errores al cancelar: 400 por motivo → 404 → 409. La devolución bloquea los lotes en el mismo orden que el consumo (D33). Pendientes menores: los componentes de `OrderSummary` en mayúsculas para calzar el JSON (mejor `@JsonProperty`); un cuerpo ausente en `cancel` da 400 genérico en lugar de 400 en `reason`.

---

## Épica 5 · Preparación y tiempo real

### LCV-HU-12 · Tablero de preparación ✅
- **CA1** Veo los pedidos `PENDING`, `IN_PREPARATION` y `READY` con mesa, mesero, ítems, observaciones y hora.
- **CA2** "Iniciar preparación" y "Listo · avisar a <mesero>" cambian el estado.
- **CA3** "Imprimir comanda" genera la tirilla de 80 mm.
- **Desviaciones:** alcance según D40. `ready` solo cambia el estado; el aviso persistido al mesero llega con HU-13/HU-14. El tablero se refresca a mano y después de cada acción hasta HU-15. `OrderResponse` suma `startedAt` y `readyAt`. Pendiente menor: en tablet la columna "Listos" baja a una segunda fila (2 columnas); evaluar 3 columnas desde tablet.

### LCV-HU-13 · Canal SSE ✅
- **CA1** Con un ticket válido me conecto a `/notifications/stream`; un ticket vencido o reutilizado → 401.
- **CA2** Recibo `heartbeat` cada 25 s; si se cae la conexión, el cliente reconecta con backoff y refresca los datos.
- **CA3** Los eventos se emiten solo **después del commit** de la transacción que los origina.
- **Desviaciones:** alcance según D41. Único evento real: `order-changed` (crear, iniciar, listo, cancelar); la tabla `notification`, `unread` y el evento `notification` llegan con HU-14. Heartbeat configurable con `app.sse.heartbeat-ms`. El cliente reconecta solo ante error de `EventSource` (sin watchdog de heartbeat). Pendientes: validar un stream real por el proxy de D23 (8091/4291) con las variables de entorno cargadas; confirmar que proxy y logs de acceso no registren la query `?ticket=`; el ticket se busca por hash, no en tiempo constante (256 bits y un solo uso, no explotable).

### LCV-HU-14 · Aviso al mesero de pedido listo ✅
- **CA1** Cuando Preparación marca listo, el mesero del pedido recibe al instante el toast "Pedido #N listo · Mesa M", la vibración, el contador en la campana y el ítem en "Listos para recoger". Los demás meseros no lo reciben.
- **CA2** Si estaba desconectado, al volver ve sus avisos no leídos.
- **CA3** "Recogido y entregado" pasa el pedido a `DELIVERED` y marca leídos sus avisos.
- **CA4** "Reenviar aviso" genera un aviso nuevo.
- **Desviaciones:** alcance según D42. Se implementó `GET /orders/mine` (estaba en docs/03 y faltaba). `notify-again` → 204 y `POST /notifications/{id}/read` → 200, ambos sin cuerpo. La campana solo se muestra al mesero (HU-15 la extiende a Preparación); enlaza a `/mesas` sin desplazarse a "Listos para recoger". Toast y vibración para cualquier evento `notification`. Pendientes menores: orden de imports y constantes en `OrderService`; prueba explícita con dos meseros conectados a la vez.

### LCV-HU-15 · Aviso a Preparación y refresco automático ✅
- **CA1** Al crear un pedido, los usuarios de Preparación conectados reciben "Nuevo pedido #N · Mesa M" y el tablero se actualiza solo.
- **CA2** Mesas, caja y tablero se actualizan ante eventos `order-changed` sin recargar la página.
- **Desviaciones:** alcance según D43. La caja aún no existe: su refresco por `order-changed` se hace en HU-16/HU-17 con `refreshOnOrderChange`. Los `ORDER_CREATED` se marcan leídos también mientras el tablero sigue abierto. Ráfagas agrupadas a 300 ms. Pendiente menor: sin prueba de reintento si falla el `POST /notifications/{id}/read` del tablero.

---

## Épica 6 · Caja y facturación

### LCV-HU-16 · Turno de caja, movimientos, arqueo y cierre ✅
- **CA1** Abrir turno (uno a la vez), registrar movimientos con concepto, conteo por denominación, diferencia y resultado, y cierre.
- **CA2** El efectivo esperado cuenta solo las facturas en efectivo **del turno**.
- **Desviaciones:** alcance según D44 y D45. Copiado y adaptado de Proto `28ca582` sin conciliación de datáfono/transferencias. Las facturas en efectivo del turno valen 0 detrás de `CashService.cashBillsTotal`, que completa HU-17 (CA2 se prueba del todo allí). Validaciones con 400; una salida mayor que el esperado → 422 (D45). Sin `@Version` en `cash_session`: bloqueo pesimista e índice único parcial. La caja arranca cerrada en el perfil `local`.

### LCV-HU-17 · Cobrar cuenta de mesa ✅
- **CA1** Sin caja abierta → no puedo cobrar y se me ofrece ir a abrirla.
- **CA2** La cuenta muestra los ítems consolidados, el total y la advertencia "N sin entregar" si aplica.
- **CA3** Efectivo con recibido < total → error; datáfono sin aprobación → error.
- **CA4** Al cobrar se crea la factura `LC-AAAA-00001` con sus líneas, todos los pedidos abiertos de la mesa pasan a `CLOSED` y la mesa queda Disponible, todo en una transacción.
- **Desviaciones:** alcance según D46. Validaciones de pago → 422 con `errors[]` (`paymentMethod` ausente → 400). El cobro bloquea primero el turno y luego los pedidos (serializa cobros entre sí y con el cierre de turno) y cierra solo los pedidos facturados: uno creado durante el cobro queda abierto para el siguiente (corrección de la revisión, con prueba de la carrera). `cash` suma las facturas en efectivo con una consulta nativa, sin depender del paquete `billing`; CA2 de HU-16 queda probado. Pendiente: facturas de ejemplo del perfil `local` (se hacen en HU-18).

### LCV-HU-18 · Factura 80 mm y reimpresión ✅
- **CA1** Tras cobrar veo "Pago registrado" con "Imprimir factura" (iframe oculto, sin ventana emergente).
- **CA2** La factura contiene los campos de la especificación §7.
- **CA3** "Facturas emitidas hoy" en Caja y el detalle en Informes permiten reimprimir.
- **Desviaciones:** alcance según D47. El detalle en Informes (CA3) queda para la Épica 7 con la misma tirilla (`bill-ticket.ts`). `GET /billing/bills` devuelve un resumen; la factura completa viaja en el detalle y en la respuesta del cobro, que suma `waiterNames` y `business`. Datos del negocio por `app.business.*`/`BUSINESS_*` (valores de la demo). "Pago registrado" reemplaza el toast del cobro. Semilla `local`: turno abierto (base 200000) y tres facturas (efectivo, datáfono, transferencia) en las mesas 1, 3 y 4, idempotente; pedido y cobro de la semilla no son atómicos (si falla el cobro, la mesa queda ocupada y se omite con aviso).

---

## Épica 7 · Informes y dashboard

### LCV-HU-19 · Dashboard ✅
- **CA1** Ventas cobradas hoy, pedidos activos (y cuántos listos), mesas ocupadas y por cobrar.
- **CA2** Para el Administrador, además: producto más vendido del mes, agotados, por vencer y con lotes vencidos (con acceso al inventario filtrado).
- **Desviaciones:** definiciones según D48. Consultas propias con `JdbcTemplate` (de Proto solo la estructura por capas). Las tres alertas cuentan productos ("con lotes vencidos" = `HAS_EXPIRED`, corrección de la revisión). "Por cobrar" incluye mesas desactivadas con pedidos abiertos. `/inventario` acepta `?state=` para los enlaces. Se borró `features/home`. Pendiente menor: la prueba de alertas fija `expired = 1` en vez de compararlo con `GET /inventory?state=HAS_EXPIRED`.

### LCV-HU-20 · Informe mensual y Excel ✅
- **CA1** Por mes: pedidos, consumo, recaudado, saldo por cobrar, ranking de más vendidos y medios de pago.
- **CA2** Detalle de cuentas con reimpresión de factura.
- **CA3** Exportación `.xlsx` con hojas Resumen, Top productos y Detalle.
- **Desviaciones:** definiciones según D49. Apache POI `poi-ooxml` 5.4.1. De Proto solo `ReportPeriod` (días inclusivos, tope de 366) y la estructura de `ExportService`/`SalesReportService`; Excel y consultas nuevos. Con el detalle de cuentas y su reimpresión queda completo CA3 de HU-18. Sin datos de ejemplo nuevos (usa las facturas de HU-18).

---

## Épica 8 · Usuarios

### LCV-HU-21 · Gestión de usuarios ✅
- **CA1** Crear (usuario único, rol, contraseña de mínimo 8 caracteres), activar o desactivar y restablecer contraseña.
- **CA2** No se puede desactivar el último administrador activo.
- **CA3** Los meseros inactivos no aparecen para asignar pedidos ni pueden iniciar sesión.
- **Desviaciones:** alcance según D50. Usuario de 3 a 30 caracteres guardado en minúsculas (`V2` conserva `varchar(40)`, así que los usuarios ya creados no se ven afectados); el cambio de rol queda fuera de la HU. El último administrador activo se protege con `FOR UPDATE` sobre los administradores activos, para serializar desactivaciones simultáneas. Un usuario desactivado no inicia sesión y su token se rechaza en cada petición (D24); sigue pendiente el refresco del rol con `/auth/me` al arrancar que se anotó en HU-01. Pantalla `/usuarios` solo para A; las pruebas del formulario y del diálogo viven en `users-page.spec.ts`.

---

## Épica 9 · Ajustes de revisión

Origen: revisión del dueño del 2026-11-28 (`docs/06-revision-ajustes.md`). Decisiones D52 a D56.

### LCV-HU-22 · CRUD de categorías ✅
- **CA1** El Administrador crea, edita y elimina categorías desde Menú; el nombre es obligatorio y único.
- **CA2** No se puede eliminar una categoría con productos asociados → 409 con mensaje claro.
- **CA3** En "Nuevo producto" y "Editar producto" la categoría se elige de una lista con las categorías existentes.
- **Desviaciones:** alcance según D57. El producto envía `categoryId` (inexistente → 422) y se retiró `findOrCreate`; sin migración nueva. Diálogo "Categorías" en Menú (ruta solo A). La carrera de borrado con productos nuevos se captura como 409. Pendientes no bloqueantes: mover `ConfirmDialog` y el parcial `modal` de `features/inventory` a `shared/` (refactor aparte, varios consumidores); spec propio para `category-dialog`; prueba que fuerce la carrera de `DataIntegrityViolation`.

### LCV-HU-23 · Formulario de producto según la demo ✅
- **CA1** Se retira el campo "Ícono o emoji"; el producto muestra el ícono por defecto como en la demo.
- **CA2** "Lote inicial" y "Temporada" dejan de marcarse "(opcional)" y se muestran como secciones desplegables.
- **CA3** Con cantidad inicial > 0 la fecha de vencimiento es obligatoria y no puede estar en el pasado; con temporada, "Disponible hasta" es obligatoria.
- **Desviaciones:** solo frontend; el contrato no cambia (`icon` sigue opcional). Al editar se reenvía el ícono existente para que `ProductService` no lo borre. Secciones desplegables con botón `aria-expanded` y panel `[hidden]`; el título muestra lo cargado (p. ej. "Lote inicial · 12 u., vence …") para que nada se envíe sin verse. CA3 ya existía en frontend y backend. Pendiente menor: sin prueba del foco al primer campo con error.

### LCV-HU-24 · Volver a la vista completa del inventario ✅
- **CA1** Tras filtrar con una tarjeta de indicador, "Ver todos" (o un segundo clic en la tarjeta activa) quita el filtro y la tabla vuelve a su estado inicial.
- **Desviaciones:** solo frontend. Segundo clic en la tarjeta activa y botón "Ver todos" (visible con cualquier filtro) reinician estado, búsqueda, categoría, temporada y página; si se llegó con `?state=` se quita de la URL (`replaceUrl`). Pendientes no bloqueantes: al cambiar de tarjeta o de estado tras llegar con `?state=`, el parámetro viejo sigue en la URL hasta limpiar; sin prueba de que "Ver todos" borre la búsqueda.

### LCV-HU-25 · Tipos de salida configurables ✅
- **CA1** El Administrador crea, edita, activa/desactiva y elimina tipos de salida de inventario (D53).
- **CA2** "Registrar salida" lista solo los tipos activos; un tipo usado en movimientos no se elimina (409), solo se desactiva.
- **CA3** Migración que crea la tabla con los tipos actuales y conserva los movimientos existentes.
- **Desviaciones:** alcance según D58. `V9__create_output_type.sql` es aditiva: siembra los 4 tipos, agrega `stock_movement.output_type_id`, completa los históricos sin cambiar su `type` y recrea el `CHECK` con `MANUAL_OUT` (verificador independiente por riesgo de datos: aprobado; `OutputTypeMigrationTest` migra V8→V9 en un esquema aparte). `consume` solo acepta `SALE` y `MANUAL_OUT`. Diálogo "Tipos de salida" en Inventario; el formulario usa `?active=true` y envía `outputTypeId`. Pendientes no bloqueantes: la prueba "Cancelar no llama a la API" es débil; faltan pruebas del 422 al registrar con tipo inactivo y del cierre del diálogo; quitar `btn small` sin estilo; el `erDiagram` de 02 no muestra `output_type`.

### LCV-HU-26 · Exportaciones CSV ✅
- **CA1** Exportar ventas, inventario y movimientos en CSV, copiando y adaptando Proto (`reports-page.html:9-15`, `movements-page.html:68`).
- **CA2** Exportar el informe de caja (turno, movimientos, arqueo y conciliación por medio) en CSV.
- **CA3** Solo el Administrador; los archivos se abren bien en Excel (UTF-8 con BOM, separador consistente).
- **Desviaciones:** alcance según D60. `CsvWriter` copiado de Proto a `shared/csv` (BOM, `;`, CRLF, escapado y prefijo `'` contra fórmulas solo en texto; montos con punto y 2 decimales), con `CsvWriterTest`. `GET /reports/export/{sales|inventory|movements|cash}.csv` solo A; aceptan `month` o `from`/`to` (mismo tope de 366 días que D49). Ventas: una fila por factura, sin detalle por ítem. Caja: una fila por turno del periodo; un turno abierto usa el esperado en vivo. En Inventario, "Exportar movimientos (CSV)" exporta el mes en curso (el rango libre se elige en Informes). Pendientes no bloqueantes: inventario y movimientos se leen completos en memoria; `ReportsService.csv` podría moverse a `core/`/`shared/` (hoy Inventario lo importa de `features/reports`).

### LCV-HU-27 · Campana del mesero con pedidos por recoger ✅
- **CA1** Al tocar la campana se listan los pedidos listos para recoger con número de pedido y mesa.
- **CA2** Desde la lista se marca "Entregado" y el contador de la campana se actualiza.
- **Desviaciones:** solo frontend, con los endpoints existentes. La campana del mesero abre una hoja (móvil) o desplegable (escritorio) con los avisos `ORDER_READY` sin leer, deduplicados por pedido; el contador es el tamaño de esa lista. "Entregado" pasa por `NotificationService.deliverOrder` (core, sin depender de `features/orders`). Capas `--z-mobile-nav`/`--z-sheet` en `shell.scss`; la topbar sube de capa solo con la hoja abierta (corrección de la revisión: con z-index fijo tapaba los modales). Ya no navega a `/mesas#listos`. Sin verificación visual en navegador.

### LCV-HU-28 · Avisos en Preparación ✅
- **CA1** Al tocar el aviso (o la campana) en el tablero de Preparación se ve el mensaje completo de la notificación.
- **Desviaciones:** solo frontend. `app-waiter-bell` se generaliza con `kind` (`waiter`/`kitchen`). Como el tablero marca leídos los `ORDER_CREATED` al llegar (D43), `NotificationService.recent` guarda los últimos 20 avisos de la sesión y la lista de Preparación sale de ahí (los leídos de sesiones anteriores no se ven). Tocar un aviso lo marca leído y lleva al tablero; el toast tocable dura 8 s y abre la lista. Corrección de la revisión: `unread`/`recent` se vacían al cerrar sesión o cambiar de usuario. Pendientes no bloqueantes: renombrar `waiter-bell` a `notification-bell`; prueba propia del cambio directo de usuario; el límite de 20 mezcla tipos de aviso.

### LCV-HU-29 · Cobrar cuenta desde el detalle de la mesa ✅
- **CA1** Administrador y Cajero ven "Cobrar cuenta" en el detalle de una mesa con cuenta abierta y abre el mismo cobro de HU-17.
- **CA2** Sin turno abierto se informa que el Administrador debe abrir la caja.
- **Desviaciones:** solo frontend; reutiliza `PayDialog` y `PaymentDone` de HU-17 sin cambios. La cuenta se consolida en `openAccountOf` (mismo criterio que `BillingService.consolidate`); el turno se consulta al pulsar "Cobrar cuenta". Aviso exacto "La caja está cerrada. El Administrador debe abrirla para cobrar."; solo el Administrador ve el enlace a `/caja`. **Depende de HU-30:** el Cajero debe conservar `GET /cash/current`. Pendientes no bloqueantes: recargar la cuenta antes de abrir el cobro (hoy usa la del momento de abrir el detalle; el servidor cobra con la real); prueba de `openAccountOf` con el mismo producto a distinto precio.

### LCV-HU-30 · Caja solo para el Administrador ✅
- **CA1** Apertura, movimientos, arqueo y cierre solo para el Administrador (D52); el Cajero recibe 403 en esos endpoints y no ve la página de Arqueo.
- **CA2** El Cajero sigue cobrando cuentas y reimprimiendo facturas con el turno abierto por el Administrador.
- **CA3** Se actualizan `docs/01-especificacion-funcional.md` §1 y §7 y `docs/03-api.md`.
- **Desviaciones:** alcance según D52, con verificador independiente de seguridad (aprobado). Apertura, movimientos, conteo y cierre pasan a `hasRole('ADMIN')`; `GET /cash/current` sigue para A y C (lo usa el cobro y HU-29). Hasta HU-33 el Cajero entra a `/caja` con una vista "Cobro" (cuentas abiertas y facturas de hoy) y, sin turno, ve "La caja está cerrada. El Administrador debe abrirla para cobrar.". El turno de ejemplo del perfil `local` lo abre el Administrador. Pendiente: `GET /cash/current` le devuelve al Cajero el resumen completo del turno (sin vista reducida).

### LCV-HU-31 · Validaciones y disposición del arqueo ✅
- **CA1** La base inicial debe ser mayor que cero (backend y frontend) (D54).
- **CA2** Ningún campo del arqueo ni de los movimientos acepta valores negativos (validación en DTO y `min="0"` en los campos).
- **CA3** El resumen "Total contado / Efectivo esperado / Diferencia / Resultado" se muestra en la parte superior de la página, como en Proto.
- **Desviaciones:** alcance según D54. Base `@Positive` en DTO y servicio ("La base inicial debe ser mayor que cero."); cantidad del conteo `@Min(0)` en DTO además del servicio. En Signal Forms se usa el validador `min()` (el atributo `min=` con `[formField]` da NG8022) y los campos bloquean `- + e . ,`. El resumen del arqueo sube a "Resultado del arqueo" y se actualiza en vivo (`countedChange`). Pendientes no bloqueantes: dos bloques de tarjetas y "Efectivo esperado" repetido (se resuelve en HU-33); `blockNegativeKeys` bloquea atajos con Ctrl/Meta; destello inicial de "Faltante" (`liveCounted` arranca en 0); prueba directa del servicio con cantidad negativa.

### LCV-HU-32 · Conciliación de datáfono y transferencias ✅
- **CA1** Al cobrar por transferencia la referencia bancaria es obligatoria y queda en la factura (D55).
- **CA2** En el arqueo el Administrador digita lo reportado por datáfono y por transferencias; se muestra esperado (facturas del turno por medio), reportado, diferencia y estado (Pendiente, Exacto, Faltante, Sobrante).
- **CA3** El cierre se bloquea si un medio con facturas en el turno no tiene reportado; las diferencias no bloquean y quedan guardadas por turno y medio.
- **CA4** Listado de facturas del turno por medio para revisarlas una por una.
- **Desviaciones:** alcance según D55, copiado y adaptado de Proto; verificador independiente (migración y contrato de cobro): aprobado. `V11__create_cash_reconciliation.sql` agrega `bill.transfer_reference` (sin CHECK, para no invalidar facturas previas; la obligatoriedad la impone el servicio) y la tabla `cash_reconciliation` (PK turno+medio). El esperado sale de las facturas del turno con consulta nativa (`cash` no depende de `billing`) y se recalcula al cerrar bajo el bloqueo del turno. Cierre sin reportado de un medio con facturas → **409** (no 422 como Proto), igual que `COUNT_REQUIRED`. Un medio sin facturas ni reportado se muestra "Exacto" y se guarda en 0. Diálogo de cierre propio (`CloseDialog`). Pendientes no bloqueantes: prueba del medio inválido (CASH) en el listado y del cierre con medio en 0; líneas de más de 120 caracteres en billing.
- Copiar y adaptar de Proto: `V7__create_cash_reconciliation.sql`, `CashReconciliation`, `CashResult.ofReconciliation`, `CashService.close`. Partir en encargo backend y frontend.

### LCV-HU-33 · Caja y Arqueo según la demo ✅
- **CA1** Dos páginas: "Caja" (Administrador y Cajero: cuentas abiertas y facturas de hoy) y "Arqueo de caja" (solo Administrador: turno, movimientos, conteo y cierre) (D56).
- **CA2** Caja muestra las tarjetas Cuentas abiertas, Total por cobrar, Facturas hoy y Cobrado hoy; cada cuenta tiene "Ver detalle completo" y "Cobrar cuenta".
- **CA3** "Facturas emitidas hoy" es una tabla con Número, Hora, Mesa, Cliente, Medio de pago, Total e Imprimir.
- **CA4** Tras cerrar, el turno se ve "Cerrado" con su resultado y el botón "Abrir nuevo turno".
- **CA5** Formulario de movimiento en orden Tipo, Concepto, Valor; en el cobro, aprobación de datáfono hasta 40 caracteres y documento/NIT hasta 20.
- **CA6** El conteo se guarda con "Guardar conteo"; "Limpiar conteo" pide confirmación (D56).
- **Desviaciones:** alcance según D56. `/caja` (A, C) y `/arqueo` (solo A, nuevo `arqueo-page`); en la barra del Admin, "Arqueo de caja" entra en la hoja "Más". Las tarjetas de Caja se calculan con las listas ya cargadas (sin endpoints nuevos). "Ver detalle completo" reutiliza `TableAccountDialog`. Arqueo con un solo bloque de seis tarjetas ("Efectivo esperado" una vez; la línea del resumen pasa a "Total esperado en caja"). `V10__widen_bill_approval_code.sql` ensancha `bill.approval_code` a 40; el documento/NIT se limita a 20 solo en el servicio (`customer_doc` sigue en 30, las facturas viejas se leen igual). Pendientes: el estado "Cerrado" vive solo en la página (al recargar vuelve a "Sin apertura"; `GET /cash/current` no devuelve el último turno cerrado); el ícono de "Arqueo de caja" reutiliza el de caja.

### LCV-HU-34 · Menú móvil con "Más" como en Proto ✅
- **CA1** En celular (≤ 700 px) la barra inferior muestra como máximo 4 accesos del rol y un botón "Más"; el resto se abre en una hoja inferior con fondo oscurecido (D59).
- **CA2** Si el rol tiene 5 accesos o menos, se muestran todos y no aparece "Más".
- **CA3** La hoja se cierra al elegir una opción, al tocar el fondo o con Escape; el botón "Más" usa `aria-expanded` y `aria-controls`.
- **CA4** En tablet y escritorio la navegación no cambia (barra lateral).
- **Desviaciones:** alcance según D59; copiado y adaptado de Proto `core/layout/shell` con el estilo activo de La Cava y cierre con Escape. Solo el Administrador (9 accesos) usa "Más"; "Más" se marca activo si la página actual está en la hoja. Pendientes no bloqueantes: cerrar la hoja en `NavigationEnd` (botón atrás); foco al abrir la hoja y al cerrarla por fondo u opción; pruebas de Escape con la hoja cerrada y del caso negativo de "Más" activo.

## Épica 10 · Cuenta abierta

Origen: revisión del dueño del 2026-11-29 (`docs/07-revision-cuenta-abierta.md`). Decisiones D61 a D65. Rama `feat/lcv-e10-cuenta-abierta`, después de fusionar la Épica 9.

### LCV-HU-35 · Cuenta de cliente (backend) ✅
- **CA1** Migración aditiva según D62: `dining_table` gana `kind`, `customer_name`, `ticket_number` (secuencia continua) y `closed_at`; las filas existentes quedan `TABLE` y no se modifica ningún dato.
- **CA2** El Administrador, el Cajero y el Mesero abren una cuenta de cliente sin QR, con nombre obligatorio (vacío → 422 en el campo); recibe el siguiente número de ticket.
- **CA3** El mesero crea pedidos en una cuenta de cliente sin escanear QR; sigue operando solo sus pedidos.
- **CA4** El listado de cuentas abiertas incluye las cuentas de cliente con nombre y ticket.
- **CA5** Al cobrar una cuenta de cliente se cierra (`closed_at`) y sale del listado; el cobro, la factura y la caja funcionan igual que hoy (D14).
- **Riesgo:** alto (migración y contrato). Commit propio y verificador independiente.
- **Desviaciones:** migración `V12` aditiva (verificada de forma independiente). Se agregó `GET /tables/tabs` (A, C, M) para que el mesero liste sus cuentas en HU-37. `customerName` de 1 a 80 caracteres; error 422 con el formato de billing. `GET /tables` y la hoja de QR solo traen mesas fijas; rotar el token o activar una cuenta de cliente → 404. Caja e informes leen `COALESCE(t.number, 0)` y la ocupación excluye las cuentas de cliente. Las vistas con `tableNumber` entero muestran 0 para la cuenta de cliente ("Mesa 0" en factura y avisos hasta HU-38 y HU-39). Pendientes no bloqueantes: reformatear el Javadoc de `invalidName` en `TableService`; pruebas de 403 para Preparación en `/tables/tabs`, del orden mixto de `open-accounts` y del 404 de `rotate-token`/`active` sobre una cuenta de cliente; carrera menor entre crear un pedido y cobrar la cuenta (bloquear la fila de la cuenta); quitar el `null` sobrante en `LocalDataSeeder`.

### LCV-HU-36 · El mesero marca Listo y Entregado ✅
- **CA1** El mesero dueño del pedido lo pasa de Pendiente a **Listo** (`PENDING → READY`) y de Listo a **Entregado** (D63); otro mesero → 404 (mismo patrón que entregar, D38); otra transición → 409.
- **CA2** Los pedidos nuevos no pasan por "En preparación"; los históricos con ese estado se siguen mostrando.
- **CA3** Se retira el aviso "pedido listo" al mesero.
- **CA4** Cancelar sigue igual: solo en Pendiente y devuelve las cantidades a sus lotes (D11).
- **Desviaciones:** se extendió `POST /orders/{id}/ready` (A, P, M) en lugar de crear un endpoint; acepta `PENDING` e `IN_PREPARATION`; cajero → 403. `notify-again` de Preparación conserva su aviso hasta HU-38. Pendientes no bloqueantes: prueba de que Preparación marca `PENDING → READY`; prueba por API de una transición inválida desde `PENDING` (hoy cubierta en `OrderStateMachineTest`); limpiar §1 de la spec sobre Preparación en HU-38.

### LCV-HU-37 · Pantalla de cuentas (frontend) ✅
- **CA1** El mesero ve "Mis cuentas" con un botón "Abrir cuenta" que pide el nombre del cliente (obligatorio) y muestra el ticket asignado.
- **CA2** En cada pedido el mesero tiene los botones "Listo" y "Entregado" según su estado.
- **CA3** Las mesas fijas y el escaneo de QR no se muestran (D65).
- **CA4** Caja lista las cuentas por nombre y ticket; los textos "Mesa" pasan a "Cuenta" donde corresponde.
- **CA5** Usable a 390 px.
- **Desviaciones:** la ruta `/mesas` se conserva; el mesero ve allí "Mis cuentas" (`waiter-tabs`). Los pedidos de la cuenta salen de `GET /orders/mine` filtrado por cuenta, así que los entregados desaparecen del detalle. El código de mesas y QR del mesero queda sin enrutar (D65). La campana no cambia. Pendientes no bloqueantes: probar 390 px en navegador (la prueba de CA5 solo revisa clases); pruebas de 409 al marcar "Entregado", del refresco por `order-changed` en `waiter-tabs` y del título "Cobrar cuenta · …"; el Cajero y el Administrador siguen viendo "Mesas" con mesas fijas y el selector de pedido dice "Mesa N" (pasa a HU-38).

### LCV-HU-38 · Tres roles y aviso al Cajero ✅
- **CA1** Preparación no aparece en la navegación, en el menú móvil ni en el alta de usuarios (D64).
- **CA2** Cuando todos los pedidos de una cuenta quedan entregados, el Cajero y el Administrador reciben el aviso "Cuenta lista para cobrar · <nombre> (ticket N)" en tiempo real y en la campana.
- **CA3** Los datos de ejemplo del perfil `local` usan cuentas de cliente y no crean usuarios de Preparación.
- **CA4** El Cajero y el Administrador ven las cuentas de cliente en lugar del tablero de mesas fijas (acceso "Cuentas"), pueden abrir una cuenta y crear pedidos en ella asignando el mesero; el selector del pedido muestra "Nombre · Ticket N" (D65).
- **Desviaciones:** el aviso "Cuenta lista para cobrar" se guarda con tipo `ORDER_READY` (sin migración), dirigido por usuario a Cajero y Administrador activos; se marca leído al cobrar. Abrir una cuenta publica `order-changed` para refrescar las pantallas. Cajero y Administrador reutilizan la vista de cuentas del mesero con estados de solo lectura. Dashboard: `occupiedTables` y `tables` se reemplazan por `openAccounts` y `accounts`; `receivable.tables` → `receivable.accounts`; `activity[].tableNumber` → `account`; `OrderView` gana `accountLabel`. La campana se muestra a todos los roles. Gestión y tablero de mesas sin rutas para nadie (D65). Pendientes no bloqueantes: carrera si dos meseros entregan a la vez los dos últimos pedidos de una cuenta (bloquear la fila de la cuenta, como en HU-35); sin aviso si el último pedido abierto se cancela; tope para el panel de cuentas del dashboard; toast si se cobra una cuenta mientras su detalle está abierto; `tableOccupancy()` sin uso; imports totalmente calificados en `NotificationService` y `UserService`; vibración del aviso en el Cajero no pedida; no se observó RED.

### LCV-HU-39 · Tirilla, informes y CSV con cuenta de cliente ✅
- **CA1** La factura en tirilla muestra el nombre del cliente y el ticket en lugar de la mesa.
- **CA2** Informes, facturas de hoy y exportaciones CSV muestran la cuenta (nombre y ticket); las facturas históricas siguen mostrando su mesa.
- **Desviaciones:** `AccountLabels.of` (en `shared`) es la única fuente del texto de cuenta ("Nombre · Ticket N" o "Mesa N"); las vistas de factura, conciliación e informes suman `accountLabel` y conservan `tableNumber`. La tirilla imprime "Cuenta: Nombre · Ticket N" para cuentas de cliente y "Mesa: N" para mesas fijas. Cambio de formato frente a D60: en `sales.csv` y en la hoja "Detalle" del Excel mensual la columna "Mesa" pasa a "Cuenta" con texto. Sin migraciones. Pendientes no bloqueantes: prueba de extremo a extremo de un nombre de cliente que empiece con `=` en `sales.csv` (hoy lo cubre `CsvWriterTest`); prueba del Excel con una cuenta de cliente; exponer el tipo de cuenta en lugar de inferirlo por `tableNumber == 0` en la tirilla; orden de imports de `AccountLabels` en `BillingService` y `CashService`; `labelOf(null)` devuelve "Mesa 0".

### LCV-HU-40 · Ajustes del recorrido completo ✅
Origen: recorrido de punta a punta en Chrome del 2026-11-29 (Admin abre caja, mesera abre cuenta y entrega, cajera cobra).
- **CA1** Al cobrar una cuenta, la campana del Cajero y del Administrador descuenta al instante el aviso "Cuenta lista para cobrar" de esa cuenta, sin recargar la página.
- **CA2** En el detalle de la cuenta, los pedidos entregados siguen visibles con su estado "Entregado" (solo lectura) hasta que se cobra la cuenta; el mensaje "Esta cuenta aún no tiene pedidos en curso" solo aparece si la cuenta no tiene ningún pedido. El mesero sigue viendo solo cuentas y pedidos que puede operar hoy.
- **CA3** Sin textos de Preparación ni de mesas para pedidos nuevos: el botón del pedido dice "Enviar pedido", el aviso dice "Pedido #N enviado." y la pestaña del navegador de Cuentas dice "Cuentas · La Cava".
- **CA4** El diálogo "Cuenta abierta" cierra con "Cerrar" (no "Listo").
- **CA5** En Arqueo, recién abierto el turno y sin conteo guardado, el resultado dice "Pendiente" (no "Faltante" ni diferencia negativa); el campo de base inicial arranca vacío, no en 0.
- **Desviaciones:** CA1 sin evento SSE nuevo: el frontend recarga `GET /notifications/unread` cuando llega `order-changed` con estado `CLOSED` (todos los usuarios conectados recargan; petición liviana). CA2: `GET /tables/{id}/account` admite al mesero en modo lectura solo para cuentas de cliente (mesa fija → 403); el mesero ve sus pedidos en curso y sus propios pedidos entregados. Pendientes no bloqueantes: guarda contra respuestas desordenadas en la recarga de no leídos; toast si se abre una cuenta recién cobrada; pruebas del 404 de cuenta inexistente para el mesero y de que el cajero sigue leyendo una mesa fija.

### LCV-HU-41 · Carta real en el perfil local ✅
Origen: pedido del dueño, 2026-11-29 (D66). Fuente: https://lacavamongui.netlify.app/
- **CA1** La carta queda en un archivo de datos del backend (categoría, nombre, descripción, precio) con los 8 combos de la carta, en la categoría **Combos**: Copa de vino + Tabla mini de quesos y frutos secos; Cerveza + Tapa española; Bebida de temporada; Sangría argentina + Mini choripán; Cuba libre + Patacones con guacamole y pico de gallo; Guaro tropical + Arepitas con chorizo en melao; Vino caliente + Tabla mini de quesos y frutos secos (todos $15.000); Alternativa sin alcohol + Un bocado a tu elección ($13.000). Nombres de #1 y #7 acortados por el límite de 60 caracteres (aprobado por el dueño, 2026-11-29); el detalle "quesos, frutas, charcutería y frutos secos" va en su descripción. Descripción del Cuba libre acortada a: "El dulce y cítrico del Cuba Libre con la frescura del guacamole y el pico de gallo, y patacones crocantes con tocineta."
- **CA2** Al arrancar con el perfil `local`, los combos se crean si no existen (idempotente, por nombre), con un lote inicial de ejemplo para que se puedan vender; en una base nueva los datos de ejemplo (cuentas, pedidos, facturas) usan los combos.
- **CA3** Los productos de ejemplo anteriores del perfil `local` se desactivan para que Menú y el pedido del mesero muestren la carta; no se borran.
- **CA4** El mesero ve los combos con su descripción y precio en "Nuevo pedido", filtrables por la categoría Combos.
- **Desviaciones:** la carta vive en `backend/src/main/resources/seed/carta.json` (leída por `MenuSeedData`), con stock mínimo 5 y lote inicial de 30 por combo (vencimiento a 365 días por el `Clock`). Los 11 productos de ejemplo se desactivan solo en el primer arranque en que se crean los combos; si el dueño reactiva uno, queda activo. El diálogo de pedido muestra la descripción del producto. Pendientes no bloqueantes: los pedidos de ejemplo toman los combos por posición en el archivo (frágil si se reordena); no se observó RED.

## Épica 11 · Despliegue en el VPS de Hostinger (pendiente, aprobada 2026-11-29)

Origen: el dueño pidió subir la app al servidor. Se copia y adapta el despliegue de Proto Inventario (`../proto-inventario-app`: `backend/src/main/resources/application-prod.yml`, `deploy/` con `render.sh`, `build-release.sh` y `remote-install.sh`, plantillas `deploy/nginx` y `deploy/systemd`, `docs/06-despliegue.md`, decisiones D75 a D80). Mismo VPS Ubuntu 26.04 de Hostinger, sin Docker: usuario `deploy` con sudo restringido, root solo por la consola web, UFW 22/80/443, PostgreSQL, Nginx + certbot, systemd. Proto ocupa 8080 en `protosport.innovaql.com`; La Cava usa **8081** y el dominio previsto `lacava.innovaql.com`.

- **LCV-HU-42 · Perfil `prod` y Administrador inicial.** ✅ `application-prod.yml` con base, secretos (`JWT_SECRET`, `QR_SECRET`) y puerto por variables de entorno; Administrador inicial creado desde variables `ADMIN_*` solo si no hay usuarios. Desviaciones: hecho según D67 (Proto 28ca582). Sin variables `ADMIN_*` y base vacía solo advierte (Proto aborta); no existe `must_change_password`. Una sola instancia en el VPS (carrera teórica entre dos arranques simultáneos). En el servidor usar `EnvironmentFile` de systemd y no dejar `.env` junto al jar. Pendientes: `backend/.env.example` con `PORT` y `ADMIN_*` (bloqueado por permisos para los agentes; lo agrega el dueño); exigir `BUSINESS_*` en prod (pasa a HU-44); prueba de arranque fallido sin secreto.
- **LCV-HU-43 · Carga única de la carta en producción** ✅ desde `seed/carta.json` (D66), sin datos de ejemplo. Desviaciones: `MenuInitializer` (solo `prod`, D68) crea Combos y los 8 combos en una transacción si no hay ningún producto; sin lotes; `MENU_SEED_ENABLED` (default true). Si falta o está mal `seed/carta.json`, el arranque en prod falla (anotar en la guía). Pendientes no bloqueantes: `CategoryService.findOrCreate` para no repetir la búsqueda de categoría; no se observó RED.
- **LCV-HU-44 · Scripts y plantillas de despliegue** ✅: release del backend y del frontend compilado, `lacava.service` en 8081, sitio Nginx con HTTPS y `/api` con SSE sin buffer (`proxy_buffering off`, timeouts largos). Desviaciones: hecho según D69 (Proto 28ca582) en `deploy/` con pruebas locales `deploy/tests/run-tests.sh` (98 ok, con falsos de ssh/systemctl/curl). El health `/api/v1/health` no trae versión: el instalador exige `"status":"UP"` y revierte a la versión anterior si falla. `BUSINESS_*` obligatorios y no vacíos en prod (`BusinessDataValidator`). El instalador aborta si falta `/etc/lacava/lacava.env`. No se copiaron `server-setup.md`, `backup.sh` ni fail2ban (van en la guía, HU-45). Para la guía: crear rol `lacava` y base `lacava` (la tabla de Proto dice `lacava`); `deploy.sh` usa `/tmp/deploy-lacava` predecible (opcional `mktemp -d`).
- **LCV-HU-45 · Guía de despliegue** ✅ en `docs/` (variables, primer arranque, respaldo de la base, redeploy). Desviaciones: guía en `docs/08-despliegue.md`. Preparación única como `root` desde la consola de Hostinger; `deploy` solo usa el sudoers restringido de §2.4 (instalador fijado `/opt/deploy/remote-install-lacava lacava 8081`, formas fijas de `systemctl`/`journalctl`). Ajustes a HU-44 en el mismo commit: instalador propio que valida app, puerto y paquete (sin enlaces simbólicos, `tar --no-same-owner`), `deploy.sh` con `mktemp -d` remoto y limpieza con `trap`, y `inlineCritical: false` en el build de producción por la CSP. Pendiente para HU-46: correr en Linux las 2 pruebas de enlaces simbólicos (en Windows se omiten) y confirmar rutas de `systemctl`/`journalctl` en el VPS; el respaldo diario depende del `backup.sh` de Proto.
- **LCV-HU-46 · Instalación en el servidor**, solo con autorización explícita del dueño para cada operación remota; no tocar Proto ni el puerto 8080.
- **LCV-HU-49 · Despliegue automático con GitHub Actions** ✅ Hecha (D84). Al hacer merge a `main`, un workflow prueba, compila el paquete en el runner y lo despliega con los mismos scripts de HU-44 (`build-release.sh`, `deploy.sh`), tras la aprobación manual del environment `production`.
  - **CA1.** `.github/workflows/deploy.yml` se dispara con `push` a `main` y con `workflow_dispatch`; `concurrency: deploy-production` con `cancel-in-progress: false`; `permissions: contents: read`.
  - **CA2.** El job `test` corre `./mvnw -B verify` (PostgreSQL 16 como service container con la base `lacava_test`), las pruebas del frontend sin modo watch y `bash deploy/tests/run-tests.sh`.
  - **CA3.** El job `deploy` depende de `test`, usa `environment: production` (con *Required reviewers*), instala la llave SSH y los `known_hosts` desde secretos, ejecuta `build-release.sh` y `deploy.sh`, y publica el `.tar.gz` como artifact con retención de 30 días (para rollback).
  - **CA4.** `deploy.sh` usa `ssh -t` solo si hay terminal (`[ -t 0 ]`); el uso manual desde el PC no cambia. La prueba de `deploy/tests/run-tests.sh` cubre ambos casos.
  - **CA5.** Nada se compila en el servidor; `remote-install.sh` y el `sudo` del servidor no cambian; ningún secreto real aparece en el repositorio.
  - **Cierre (2026-12-13):** primer despliegue automático correcto (run Deploy #2, PR #22, aprobado en el environment `production`): `VERSION=ba8d80d`, `previous=7bd8f95`, health `UP` y `db` `UP`, sin errores en `journalctl`. Desviación: `backend/mvnw` estaba en git sin permiso de ejecución (100644) y el primer run falló en «Backend tests» (exit 126); se corrigió a 100755 en el PR #22.
  - **CA6.** `docs/08-despliegue.md` documenta la llave de CI restringida, los secretos del environment, el lanzamiento manual, la lectura del resultado y el rollback con el artifact.

Antes de instalar (pendientes de seguridad del VPS, registrados al desplegar Proto): rotar la contraseña de root (expuesta), regenerar la clave SSH (passphrase perdida) y re-emitir el certificado de Proto antes de febrero de 2027.

## Pendientes de despliegue

- **Cargar la carta real en producción.** Fuente: https://lacavamongui.netlify.app/ (dato del dueño, 2026-11-29). Se carga una sola vez en el servidor, no en la base local. Un agente lee la carta y crea categorías y productos (nombre, categoría, precio); antes confirma con el dueño lo que la carta no trae (stock mínimo y lotes iniciales). Si son muchos productos, evaluar un importador CSV copiado de Proto.

## Épica 12 · Inventario persistente de productos (aprobada; en curso)

Fuente funcional: `docs/Prompt_Agente_Inventario_La_Cava_Fase_1_actualizado.md`. Referencia visual: `docs/la_cava_inventario_fase1_demo_historial_actualizada.html`. No reemplazar la aplicación con la demo ni usar su `localStorage` como persistencia de producción. Diagnóstico y modelo de extensión aprobados por el dueño el 2026-11-30 (D70); conservar el inventario existente como fuente única de existencias.

### LCV-HU-47 · Catálogo e historial persistente de inventario 🔄 En curso
- **Estado:** diagnóstico/modelo/contrato aprobados (D70–D73); implementación backend y frontend en curso.
- **Alcance propuesto:** Fase 1 del documento fuente: productos, categorías, existencias y mínimos, entradas, salidas manuales, ajustes, historial persistente de solo lectura y eventual integración con Pedidos solo si el evento y el vínculo se aprueban y son seguros.
- **Criterios de aceptación:** los criterios 1–12 y 15–17 de §7 del documento fuente; cada criterio incluido debe tener prueba automatizada según la regla de este backlog. Los criterios 13–14 quedan condicionados y no se declaran cumplidos: el flujo actual descuenta al crear `PENDING`, no hay idempotencia demostrada por reintento ni enlace de compensación por ítem; D70 excluye modificar Pedidos en esta entrega.
- **Fuera de alcance:** recetas, ingredientes asociados a platos, consumo de ingredientes y costos/rentabilidad por porción (documento fuente §1).
- **Decisión de cantidades:** resuelta por el dueño el 2026-11-30 (D71): usar solo cantidades enteras en esta fase; cualquier soporte fraccionario queda para una decisión futura.
- **Decisión de catálogo:** resuelta por el dueño el 2026-11-30 (D72): solo productos vendibles del Menú, con precio de venta real; no se crearán artículos de inventario no vendibles.
- **Ajuste positivo:** cuando el conteo real supere el stock actual, registrar la diferencia como un lote nuevo con fecha de vencimiento real (D73); la UI pedirá esa fecha. El ajuste negativo consume lotes FEFO. No usar fechas inventadas.
- **Base local aislada:** D74 aprobada el 2026-11-30. `lacava_inventario_fase1` fue creada por el dueño, el perfil `local` la usa y Flyway aplicó hasta V13; `GET /api/v1/health` confirmó `UP`. La base anterior permanece intacta; no ejecutar `flyway repair`.
- **Integración futura:** D75 documenta la comparación previa de esquemas e historiales, migraciones aditivas probadas sobre una copia de la base definitiva, verificación de datos y exclusión de datos ficticios. No se comparará ni modificará la base actual durante esta fase aislada.
- **Corrección de interfaz (T5 reabierta, L17):** la vista principal debe seguir el demo de Productos/Categorías/Movimientos y dejar de presentar como pantalla principal la tabla antigua centrada en lotes, temporadas y vencimientos; conservar las operaciones FEFO en sus flujos pertinentes.
- **Estado T5 (2026-11-30):** vista `/inventario` reemplazada por Productos/Categorías/Movimientos; tarjetas "Por vencer"/"Con lotes vencidos" del tablero SIN CAMBIOS (siguen enlazando a `/inventario`; el retiro del enlace de L19 queda como tarea independiente por decisión del dueño); sin control nuevo de vencimientos ni lotes (ampliación futura). `npm test` 548 pruebas y `npm run build` pasan. **Validación visual (2026-11-30, Chrome, iframe a 390/768/1920 px, sin desbordamiento horizontal):** Productos, Categorías y Movimientos se ven correctos; dos observaciones menores (selects truncados en 768 px; "Venta: $…" pegado al nombre en escritorio) corregidas en `menu-page.scss` y reverificadas en pantalla de 2552 px y a 768 px; `npm test` 548 y `npm run build` pasan. **Pendiente:** decisión de commit. Aviso de build: `menu-page.scss` excede 4 kB (5.76 kB).
- **Orden ODD:** (1) congelar el contrato compatible con el modelo existente; (2) backend, migración y pruebas; (3) frontend basado en la demo y pruebas responsive; (4) verificar suites, contrato y preservación de datos; (5) mantener sin cambios el descuento actual de Pedidos y no añadir un segundo descuento. El detalle y estado por tarea están en `odd/tasks/inventario-fase1-historial.md`.

### LCV-HU-48 · Fase de Recetas y Descuento de Insumos 🔄 En curso
- **Estado:** propuesta P6 aprobada por el dueño el 2026-12-05; backend y frontend implementados en la rama `feat/lcv-recetas-descuento-insumos`; pendientes la revisión independiente del riesgo de concurrencia y el cierre. Especificación y tareas: `odd/tasks/recetas-descuento-insumos.md`.
- **Alcance:** recetas planas (`recipe_line`, V19 aditiva) con editor en el Menú; al crear el pedido se descuentan los insumos de la receta con el mismo `InventoryService.consume`, FEFO, en orden ascendente de `productId` y con `order_item_lot`; stock insuficiente rechaza el pedido completo; cancelar devuelve a los lotes exactos una sola vez (D11, D76).
- **Fuera de alcance:** sub-recetas (guacamole, chimichurri y melao se manejan como insumos planos), cantidades decimales (D71: unidad base entera por insumo), estado «validada» de receta, carga de recetas del recetario (las cantidades son orientativas y las carga el dueño desde el editor tras probarlas). Un producto sin receta se vende sin descontar ingredientes.
- **Plantilla de insumos:** `docs/12-insumos-recetario.md` (columna «Unidad base» por definir por el dueño).
