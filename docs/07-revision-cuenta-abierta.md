# 07 · Revisión: cuenta abierta en lugar de mesa

Estado: **aprobado el 2026-11-29**. Pasado al backlog (Épica 10) y a decisiones (D61 a D65).
Fecha: 2026-11-29. Base: rama `feat/lcv-e9-ajustes` (Épica 9 cerrada, sin fusionar).

## 1. Contexto

El dueño informó cómo opera el negocio:
- Es una plazoleta: no hay personal de preparación.
- Los roles son Administrador, Cajero y Mesero. El mesero atiende, toma el pedido y lo prepara.
- Los clientes piden en la barra y no tienen mesa fija.

Se descartó rehacer el flujo (pedido sin mesa, cobro por pedido, borrar mesas, QR e historial): son 9 HU de riesgo alto, con borrado irreversible de facturas y pedidos. Las facturas son registros contables, y los turnos cerrados y la conciliación (HU-32) dependen de ellas.

**Enfoque aprobado (2026-11-29): "cuenta abierta".** La mesa deja de ser un mueble y pasa a ser el contenedor de los pedidos de un cliente. Se conserva el cobro por cuenta (D14) y todo el historial.

## 2. Modelo propuesto

| Hoy | Con cuenta abierta |
|---|---|
| Mesa fija con número, QR y PIN (`dining_table`) | **Cuenta**, de dos tipos: **Mesa** (fija, con QR, como hoy) y **Cliente** (temporal, sin QR). |
| El mesero abre una mesa solo escaneando el QR (spec §1, §3.1) | Una cuenta de cliente se abre sin QR, con el nombre del cliente y un número de ticket automático. Las mesas fijas siguen con QR. |
| Los pedidos van a una mesa (`customer_order.table_id`) | Sin cambio. `table_id` apunta a la cuenta, sea mesa o cliente. |
| Se cobra la cuenta completa de la mesa (D14, D46) | **Sin cambio.** Al cobrarla, la cuenta de cliente se cierra y sale de la lista. La mesa fija vuelve a quedar disponible, como hoy. |
| Preparación inicia y marca listo (spec §3.2, §4) | El **mesero dueño del pedido** marca **Listo** y luego **Entregado**. |
| Rol Preparación con tablero `/kitchen` | Se oculta de la navegación y del alta de usuarios. Su código no se borra en esta épica. |
| Aviso "pedido listo" al mesero (HU-27) | Deja de tener sentido, porque el mesero marca listo él mismo. El aviso pasa al Cajero: "Cuenta lista para cobrar". |
| Textos de la interfaz: "Mesa", "Mis mesas" | "Cuenta", "Mis cuentas". En la tirilla y el CSV se muestra la mesa o el nombre y el ticket. |

**Datos:** una migración nueva, solo con agregados, sobre `dining_table`:
- `kind`: TABLE o TAB.
- `customer_name`.
- `ticket_number`, con su propia secuencia.
- `closed_at`.
- `number`, `qr_token` y `pin` pasan a admitir nulos, solo para TAB, con una restricción `CHECK` por tipo.

Las filas existentes quedan como TABLE. No se borra ni se modifica ningún dato. Internamente se conserva el nombre `table`/`tableId` para no romper los contratos de la API; el cambio de nombre es solo de interfaz.

**Estados del pedido:** el enum no cambia. El mesero pasa de PENDING a READY sin pasar por IN_PREPARATION. IN_PREPARATION queda sin usar, pero sigue siendo válido para los datos históricos. D11 no cambia: se cancela solo en PENDING y devuelve las cantidades a sus lotes.

## 3. Qué se conserva y qué queda obsoleto

**Se conserva:**
- Menú, inventario FEFO y caja (turno, arqueo, conciliación).
- Cobro por cuenta (HU-17, HU-29), Caja con cuentas abiertas (HU-33), facturas, CSV e informes.
- Usuarios y todo el historial.

**Queda obsoleto, pero no se borra todavía:**
- Tablero de Preparación y avisos de Preparación (HU-28).
- La campana del mesero con pedidos listos (HU-27). Se reutiliza para los avisos del Cajero.

Se retirarán en una épica posterior, cuando el modelo nuevo esté probado en la operación real.

## 4. Épica 10 · Cuenta abierta (HU propuestas)

| HU | Ajuste | Riesgo |
|---|---|---|
| LCV-HU-35 | **Cuenta de cliente (backend).** La migración de §2. `POST /tables/tabs` (A, C, M) abre una cuenta con nombre y ticket. El listado incluye las cuentas abiertas de ambos tipos. El cobro cierra la cuenta TAB (`closed_at`). El mesero opera cuentas TAB sin QR. | Alto (migración, contrato). Commit propio y verificador independiente. |
| LCV-HU-36 | **Mesero marca Listo y Entregado.** Agrega la transición PENDING → READY en `OrderStateMachine`, solo para el mesero dueño del pedido. Entregado no cambia. Los avisos de "listo" al mesero se retiran. | Medio (permisos y estados). |
| LCV-HU-37 | **Pantalla de cuentas (frontend).** "Mis cuentas" para el mesero, con "Abrir cuenta" (nombre del cliente) y escaneo de QR para las mesas fijas. La Caja lista cuentas de mesa y de cliente. Los textos "Mesa" pasan a "Cuenta" donde corresponde. | Medio. |
| LCV-HU-38 | **Tres roles.** Preparación sale de la navegación, del menú móvil (HU-34) y del alta de usuarios. Aviso al Cajero "Cuenta lista para cobrar" cuando todos los pedidos de una cuenta están entregados. Se actualizan los datos de ejemplo del perfil `local`. | Medio. |
| LCV-HU-39 | **Tirilla, informes y CSV.** Muestran la mesa, o el nombre y el ticket del cliente. Los informes no dependen de la mesa física. | Bajo. |

Orden: HU-35 → HU-36 → HU-37 → HU-38 → HU-39. Rama nueva `feat/lcv-e10-cuenta-abierta`, después de fusionar la Épica 9.

## 5. Decisiones que cambian (se registrarán como D61 en adelante)

- **Spec §1, roles:** quedan tres roles activos. El Mesero abre cuentas de cliente sin QR y marca listo y entregado. Preparación queda inactivo.
- **Spec §3.1 y §3.2:** el pedido puede ir a una cuenta de cliente, y la transición PENDING → READY es del mesero.
- **Spec §4:** cambian los avisos. Se retira el aviso al mesero y se agrega el aviso al Cajero.
- **Spec §5:** las mesas fijas se conservan, pero dejan de ser obligatorias.
- **D14 y D46 no cambian:** la cuenta se sigue cobrando completa.

## 6. Decisiones pendientes del dueño

1. ~~**Ticket:** ¿número continuo o reiniciado cada día?~~ **Resuelto (2026-11-29):** continuo.
2. ~~**Nombre del cliente:** ¿obligatorio u opcional?~~ **Resuelto (2026-11-29):** obligatorio.
3. ~~**Botones del mesero:** ¿dos pasos o uno solo?~~ **Resuelto (2026-11-29):** dos pasos. El mesero prepara y marca **Listo**; el pedido espera hasta que llama al cliente por su nombre; cuando el cliente lo recoge, marca **Entregado**.
4. ~~**Mesas fijas:** ¿las siguen usando?~~ **Resuelto (2026-11-29):** no; "es dinámico, ahora es por cliente". Las cuentas son siempre de cliente. Las mesas fijas y el escaneo de QR se ocultan de la interfaz (HU-37); los datos y el código se conservan.
