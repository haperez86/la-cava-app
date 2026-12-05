# 01 · Especificación funcional — La Cava

Restaurante/bar de copas y tablas con 12 mesas (configurable). Los meseros toman pedidos en el celular escaneando el QR de la mesa; Preparación recibe las comandas y avisa cuando están listas; el cajero cobra la cuenta de la mesa e imprime la factura; el administrador gestiona menú, inventario por lotes, informes y usuarios. Demo de referencia: `demo/index.html`.

## 1. Roles

| Rol | Puede |
|---|---|
| **Administrador** | Todo (excepto lo retirado en D64 y D65: Preparación y las mesas fijas con QR no aparecen en la interfaz). |
| **Cajero** | Dashboard, "Cuentas" (todas las cuentas de cliente abiertas con el estado de sus pedidos), abrir cuentas, crear pedidos en una cuenta (asignando mesero), recibir el aviso "Cuenta lista para cobrar", cobrar cuentas, facturas y reimpresión con el turno de caja abierto por el Administrador. No abre ni cierra la caja, ni registra movimientos ni arqueo (D52). |
| **Mesero** | Solo "Mis cuentas": abrir una cuenta con el nombre del cliente, agregarle pedidos y marcar sus pedidos Listo y Entregado (D63). Ve sus pedidos en curso. |
| ~~Preparación~~ | **Inactivo desde HU-38 (D64):** no aparece en la navegación ni se asigna a usuarios nuevos; los usuarios existentes y la ruta `/preparacion` se conservan sin enlace. El tablero de comandas queda como histórico. |

Los roles activos son tres: Administrador, Cajero y Mesero.

## 2. Menú y productos

- Campos: nombre (único), categoría, precio (> 0), descripción, ícono o emoji, stock mínimo, activo, y temporada opcional: nombre y fecha "disponible hasta".
- **Disponible para la venta** = activo **y** no fuera de temporada (`hoy ≤ disponible hasta`) **y** con existencia vigente > 0.
- Motivo de no disponible, mostrado al mesero: *Retirado de la carta*, *Fuera de temporada*, *Agotado*.
- Filtros: texto, categoría y estado (En la carta, Agotados, De temporada, Fuera de temporada, Inactivos).

## 3. Pedidos y estados

### 3.1 Creación
- **Mesero**: solo desde una mesa cargada por QR. El mesero queda asignado automáticamente.
- **Cajero o Administrador**: eligen la mesa y el mesero (de la lista de meseros activos).
- Ítems con cantidad > 0, observación por ítem (máx. 80 caracteres) y observación general (máx. 140).
- Al crear: valida disponibilidad, consume lotes en orden **FEFO** dentro de la misma transacción, registra los movimientos y deja el pedido en `PENDIENTE`. Si un producto no alcanza → 422 indicando el producto y lo disponible; no se guarda nada.
- Una mesa puede tener varios pedidos abiertos; todos forman su **cuenta**.

### 3.2 Máquina de estados

```
PENDIENTE ──(Mesero: marcar listo)──▶ LISTO ──(Mesero: confirmar entrega)──▶ ENTREGADO
    │                                                                                │
    └──(Admin/Cajero: cancelar, con motivo)──▶ CANCELADO   (Cajero: cobrar cuenta) ──▶ CERRADO ◀┘
```

- D63: el mesero dueño del pedido (o el Administrador) lo pasa de `PENDIENTE` a `LISTO` y de `LISTO` a `ENTREGADO`; los pedidos nuevos ya no pasan por `EN_PREPARACION`.
- Se conservan `PENDIENTE → EN_PREPARACION → LISTO` (Preparación) solo para el histórico y el tablero inactivo; los pedidos históricos `EN_PREPARACION` se siguen mostrando.

- `CANCELADO` solo desde `PENDIENTE`; devuelve a sus lotes las cantidades consumidas (si el lote ya venció, la cantidad devuelta queda vencida).
- Cobrar la cuenta pasa a `CERRADO` todos los pedidos abiertos de la mesa (`PENDIENTE`, `EN_PREPARACION`, `LISTO`, `ENTREGADO`). La caja muestra cuántos no han sido entregados como advertencia, sin bloquear.
- Cualquier otra transición → 409.

### 3.3 Estado visible de la mesa
- **Disponible** (sin pedidos abiertos) u **Ocupada**.
- Si está ocupada, se muestra la etapa más urgente de sus pedidos: **Listo para recoger** > **En preparación** > **Pendiente** > **Servido** (todos entregados).
- El mesero también ve "Mis pedidos en curso" (sus pedidos no entregados, con su estado).

## 4. Preparación y avisos en tiempo real

- Tablero con pedidos `PENDIENTE`, `EN_PREPARACION` y `LISTO`, ordenados por estado y antigüedad, con mesa, mesero, ítems, observaciones y hora.
- **Marcar listo** pasa el pedido a `LISTO` y ya **no crea aviso** al mesero (D63: es el mesero quien lo marca); solo se emite `order-changed` para refrescar pantallas. **Reenviar aviso** (Preparación, histórico) sigue creando un aviso.
- Preparación recibe al instante los pedidos nuevos (aviso y contador de pendientes).
- **Cuenta lista para cobrar (HU-38):** cuando un pedido pasa a `ENTREGADO` y con eso ningún pedido abierto de la cuenta queda `PENDIENTE`, `EN_PREPARACION` ni `LISTO`, se guarda un aviso para cada Cajero y Administrador activo con el texto "Cuenta lista para cobrar · <nombre> (ticket N)" (cuenta fija histórica: "Cuenta lista para cobrar · Mesa N"). Se envía por SSE tras el commit, aparece en la campana y en un toast, y se marca leído al cobrar la cuenta.
- Todas las pantallas abiertas (cuentas, caja, dashboard) se actualizan solas ante cambios de pedidos; abrir una cuenta también emite `order-changed`.
- Los avisos se guardan: si el mesero estaba desconectado, al volver ve sus avisos no leídos. Confirmar la entrega marca como leídos los avisos de ese pedido.
- Limitación conocida: con la app cerrada no llega aviso (Web Push está fuera de alcance).

## 5. Mesas y QR

> **Oculto en la interfaz desde HU-38 (D65):** las mesas fijas, el QR y su administración no tienen acceso para ningún rol; el código y los endpoints se conservan. El servicio se organiza por cuentas de cliente (nombre y ticket).

- Mesas con número único y estado activo. El administrador puede agregar o desactivar mesas.
- Cada mesa tiene un **QR** cuyo contenido es `LACAVA:MESA:<número>:<token>`, donde el token es un HMAC del número con `QR_SECRET`. Esto evita que alguien abra una mesa con un QR inventado.
- El administrador puede imprimir los QR (una hoja con todos, o uno por mesa) y regenerar el token de una mesa (invalida el QR anterior).
- Escaneo: `BarcodeDetector` si existe, si no `@zxing/browser`. Como respaldo se escribe el código manualmente; para el modo manual se acepta el **número de mesa más un PIN** de 4 dígitos que se genera junto con el token y se imprime bajo el QR.

## 6. Inventario por lotes

- La existencia se controla **por producto con lotes**. Una preparación puede tener una **receta** opcional (insumos con cantidad entera en la unidad base de cada insumo): al crear el pedido se descuentan sus insumos con FEFO, en la misma transacción; sin receta no se descuenta ningún ingrediente (P6, «Fase de Recetas y Descuento de Insumos»). Recetas planas, sin sub-recetas.
- Cada entrada crea un **lote**: producto, cantidad, fecha de vencimiento (obligatoria, ≥ hoy), temporada opcional (por defecto la del producto) y fecha de recepción.
- **Existencia vigente** = suma de lotes no vencidos (`vence ≥ hoy`) con cantidad > 0.
- **Consumo FEFO**: al vender se descuenta primero del lote que vence antes.
- **Salidas manuales**: Merma, Producto dañado, Consumo interno o Ajuste, con cantidad ≤ vigente (consumo FEFO) y observación.
- **Baja de vencidos**: una acción deja en 0 todos los lotes vencidos con cantidad > 0, registrando un movimiento por lote.
- **Alertas**: agotados (activos y en temporada con vigente = 0), stock bajo (vigente ≤ mínimo), por vencer (próximo lote vence en ≤ 3 días) y con lotes vencidos.
- Vista de inventario con filtros (texto, categoría, estado, temporada), detalle de lotes por producto y movimientos recientes.

## 7. Caja y facturación

- Un solo turno abierto a la vez; base inicial ≥ 0; movimientos de entrada y salida con concepto. **Apertura, movimientos, arqueo y cierre son solo del Administrador (D52)**; el Cajero cobra y reimprime con el turno que abrió el Administrador y, si la caja está cerrada, ve "La caja está cerrada. El Administrador debe abrirla para cobrar."
- **Cobrar** requiere caja abierta. Cobra la cuenta completa de la mesa (suma de sus pedidos abiertos).
- Medios: **Efectivo** (recibido ≥ total; calcula vueltas), **Transferencia**, **Datáfono** (aprobación obligatoria).
- Cliente opcional: nombre, CC/NIT y correo.
- Se genera una **factura** con número `LC-<año>-<consecutivo de 5 dígitos>`, vinculada al turno, al cajero y a los pedidos cerrados, con una copia de nombre, precio y cantidad de cada ítem.
- Factura en **tirilla de 80 mm**: datos del negocio, número, fecha, mesa, mesero(s), cajero, cliente, ítems consolidados por producto (cantidad, precio unitario y valor), total, medio de pago, aprobación, recibido y vueltas. Leyenda de documento no electrónico.
- Tras cobrar se ofrece **Imprimir factura**; en Caja está la lista "Facturas emitidas hoy" con reimpresión.
- **Efectivo esperado** = base + facturas en efectivo **del turno** + entradas − salidas.
- Arqueo por denominaciones (las mismas de Proto) y cierre que guarda esperado, contado y diferencia.

## 8. Informes

- Selector de mes (y rango libre opcional).
- Indicadores: pedidos, consumo total, recaudado, saldo por cobrar.
- Ranking de **productos más vendidos** (unidades y valor), ventas por medio de pago.
- Detalle de cuentas con reimpresión de factura.
- Exportación a Excel (`.xlsx`) con resumen, ranking y detalle.
- Dashboard: ventas cobradas hoy, pedidos activos (y cuántos listos), mesas ocupadas, por cobrar; estado de las mesas (primeras 8) y actividad reciente (últimos 6 pedidos) como en la demo; para el Administrador también el producto top del mes y las alertas de inventario.

## 9. Usuarios
- Crear (usuario único, nombre, rol Administrador, Cajero o Mesero —Preparación se rechaza con 422 en `role`—, contraseña de mínimo 8 caracteres), activar o desactivar y restablecer contraseña.
- No se puede desactivar el último administrador activo.
- Un mesero desactivado no aparece para asignar pedidos; sus pedidos abiertos se conservan.

## 10. Reglas transversales
- Moneda COP sin decimales en pantalla. Todo cambio de dinero o existencias registra usuario y fecha.
- Nada se borra físicamente: productos, mesas y usuarios se desactivan; pedidos se cancelan.
