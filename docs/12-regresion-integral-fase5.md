# Regresión integral final (Fase 5)

Fecha: 2026-12-01. Rama `fix/lcv-fase5-regresion`, basada en `fix/lcv-fase4-menu-inventario` (`1ae597f`). Sin cambios de código en esta fase: solo validación.

## Entorno de pruebas

- Backend con perfil `local` apuntando a un **esquema aislado** `f5_regresion` dentro de `lacava_test` (puerto 8091); frontend en el 4291. La base `lacava_inventario_fase1`, el turno local #2 y `application-local.yml` no se tocaron. El log de Flyway confirma `lacava_test?currentSchema=f5_regresion` y 16 migraciones aplicadas desde la V1 hasta la V16.
- El seeder local crea cobros de los cinco medios. Para ver el «TRANSFER histórico» se marcó con SQL una transferencia sembrada como `legacy_transfer = true` (solo en el esquema aislado), simulando datos anteriores a V15.
- Preparado por API (punto de partida, no flujo validado): dos cuentas que debían quedar abiertas y una cuenta que se cobró después del conteo (`F5 Abierta A`, `F5 Abierta B`, `F5 Tardia C`).
- Todo lo demás se hizo desde la interfaz.

## Suites técnicas

| Suite | Resultado |
|---|---|
| Backend `./mvnw clean verify` | 548 pruebas, 0 fallos |
| Frontend `npm test` | 634 pruebas, 0 fallos |
| Build `npm run build` | OK, con los 2 avisos SCSS previos sin crecer (`menu-page.scss` 7.78 kB y `movement-history.scss` 5.84 kB) |
| Concurrencia e idempotencia | `OrderConcurrencyIdempotencyIntegrationTest` 7, `CashCloseConcurrencyIntegrationTest` 8, `CashCloseGuardsIntegrationTest` 13, `BillingIntegrationTest` 22: todas en verde |
| Migraciones | `PaymentMethodsMigrationTest` (V14→V15, con datos históricos), `CashHistoryMigrationTest` (V15→V16), `InventoryHistoryMigrationTest`: en verde. Además, la cadena V1→V16 se aplicó limpia en el esquema aislado |

## Matriz funcional (desde la interfaz salvo que se indique)

| Flujo | Resultado |
|---|---|
| Crear una cuenta y registrar varios pedidos | OK: 2 pedidos ($41.000 y $15.000) en la misma cuenta; total $56.000 |
| Descuento de inventario al crear pedidos | OK: Alternativa 27→25, Bebida 27→26, Cerveza 27→26 |
| FEFO y trazabilidad de lotes | OK: con un lote nuevo que vence antes (30/06/2027) y otro existente (01/12/2027), 2 cervezas salieron del lote de vencimiento anterior (5→3) |
| Cancelar y devolución | OK: aviso «Las cantidades volvieron a sus lotes»; el lote volvió a 5/5; movimiento «Devolución por cancelación +2» |
| Cobro en efectivo | OK: factura LC-2026-00006, recibido $60.000, vueltas $4.000. Valor insuficiente: «El valor recibido es menor que el total.» |
| Nequi | OK: LC-2026-00007. Sin referencia: «Indica la referencia del pago de Nequi.»; más de 40 caracteres: «Máximo 40 caracteres.» |
| Daviplata | OK: LC-2026-00008 con referencia |
| Transferencia nueva | OK: LC-2026-00009 con referencia |
| Datáfono | OK: LC-2026-00010 con número de aprobación |
| Transferencia histórica | OK: se muestra «Transferencia sin especificar» en facturas, arqueo, conciliación, historial e informes |
| Efectivo esperado | OK: $301.000 = base $200.000 + ventas en efectivo $101.000; los digitales no suman |
| Conciliación por medio | OK: cinco baldes; el datáfono con $80.000 reportados contra $84.000 mostró «Faltante −$4.000» |
| Conteo desfasado y reconfirmación | OK: tras un cobro posterior aparece «Hubo movimientos después de guardar el conteo… Hasta entonces no se puede cerrar la caja»; al reconfirmar desaparece |
| Cierre con cuentas abiertas | OK: «Hay 2 cuentas abiertas sin cobrar por $28.000», casilla obligatoria; Cancelar no cierra; confirmado, cierra. Cuentas, pedidos y facturas quedaron idénticos (11 facturas antes y después) |
| Historial de turnos, movimientos y observaciones | OK: el turno #1 muestra observaciones, «Se cerró con 2 cuentas abiertas…», facturado por medio, conciliación y conteo; los movimientos manuales de un turno nuevo aparecen en «Movimientos de caja» |
| Historial solo ADMIN | OK: cajera y mesero reciben 403 en `/cash/sessions`, `/cash/sessions/{id}` y `/cash/history`; la cajera no ve la entrada de menú y la ruta directa la devuelve al Dashboard |
| Stock mínimo opcional | OK: vaciar el mínimo en Inventario muestra «Sin mínimo» |
| Conservación del mínimo al editar desde el Menú | OK: cambiar la descripción de «Bebida de temporada» dejó `minStock` en 5 |
| Selector de unidad de control | OK: aparece seleccionada («Unidad») en Menú e Inventario |
| Cobrar sin turno abierto | OK: «Cobrar cuenta» deshabilitado con aviso «Se requiere un turno abierto»; el backend responde 409 |
| Salida mayor al efectivo esperado | OK: «La salida supera el efectivo esperado ($170.000)» |
| Informes, Dashboard y Usuarios | OK: recaudado $408.000 por medio, saldo por cobrar $28.000, consumo $436.000; Dashboard $408.000 en 11 facturas |

## Validación visual

22 pantallas y diálogos × 4 anchos (360, 390, 768 y 1272 px) medidos con un iframe del mismo origen: cero botones o pastillas partidos, cero celdas partidas, cero contenido fuera de contenedores con scroll, y todos los diálogos caben en pantalla. Tres pantallas (Pedidos a 768 px, Caja e Informes) reportan un `scrollWidth` mayor que el ancho porque contienen tablas dentro de un contenedor con scroll controlado (`table-wrap`); la página no se desplaza porque `html` y `body` usan `overflow-x: clip`.

## Observaciones

- **Informes y Dashboard cuentan distinto el producto más vendido.** Informes suma los pedidos aún abiertos («Unidades pedidas») y el Dashboard solo lo cobrado: 7 unidades y $91.000 contra 6 y $78.000. La diferencia corresponde exactamente a la cuenta abierta.
- **No se guardó un producto nuevo desde la interfaz** en esta regresión (se abrió el formulario en Menú e Inventario); la creación está cubierta por `ProductIntegrationTest`.
- **Efecto de la validación:** abrir el diálogo de cierre de caja guarda el conteo del turno.
