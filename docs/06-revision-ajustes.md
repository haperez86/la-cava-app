# 06 · Revisión de ajustes (propuesta, pendiente de aprobación)

Estado: **aprobado el 2026-11-28**. Pasado al backlog (Épica 9) y a decisiones (D52 a D56).
Fecha: 2026-11-28. Rama de trabajo: `feat/lcv-e8-usuarios`.

## 1. Épica 9 · Ajustes de revisión (HU propuestas)

| HU | Módulo | Ajuste | Nota |
|---|---|---|---|
| LCV-HU-22 | Menú | CRUD de categorías; en "Nuevo producto" la categoría se elige de una lista. | No eliminar categoría con productos (409). |
| LCV-HU-23 | Menú | Retirar el campo "Ícono o emoji" (la demo asigna 🍽️). "Lote inicial" y "Temporada" dejan de decir "(opcional)" y se muestran como secciones desplegables. | Reglas de la demo: cantidad > 0 exige vencimiento; temporada exige "Disponible hasta". |
| LCV-HU-24 | Inventario | Al filtrar haciendo clic en una tarjeta de indicador, poder volver a "Ver todos". | — |
| LCV-HU-25 | Inventario | CRUD de los tipos de salida (campo "Tipo" de "Registrar salida"). | Hoy es fijo (D33): cambia el modelo y exige migración. |
| LCV-HU-26 | Informes | Exportar inventario, movimientos, ventas y caja en CSV. | Base en Proto: `reports-page.html:9-15`, `movements-page.html:68`. |
| LCV-HU-27 | Mesero | La campana abre la lista de pedidos listos para recoger (pedido y mesa) y desde ahí se marca "Entregado". | Demo: `deliverOrder`. |
| LCV-HU-28 | Preparación | Clic en la ventana o la campana muestra el mensaje del aviso. | — |
| LCV-HU-29 | Cajero | "Cobrar cuenta" desde el detalle de la mesa. | Demo: `canPay` para Admin y Cajero. Corrige HU-17. |
| LCV-HU-30 | Caja | Todo el módulo de caja (apertura, movimientos, arqueo y cierre) solo para el Administrador. El Cajero solo cobra cuentas y reimprime facturas, con el turno que abrió el Administrador. | **Aprobado por el dueño (2026-11-28).** Cambia `01-especificacion-funcional.md:10`; registrar como D#. |
| LCV-HU-31 | Caja | Validaciones y disposición del arqueo (ver §2). | — |
| LCV-HU-32 | Caja | Conciliación de datáfono y transferencias (ver §3). | La más grande; partir en backend y frontend. |
| LCV-HU-33 | Caja y cuentas | Rehacer Caja y Arqueo según la demo (ver §4). | Base para HU-29, HU-30 y HU-31. |

## 2. Caja: validaciones y disposición (LCV-HU-31)

| Pedido | Situación actual | Cambio propuesto |
|---|---|---|
| Base inicial distinta de cero | Se permite base 0 (`CashController.java:91`, `CashService.java:67`, `cash-page.ts:59-65`). | Base > 0 en backend (`@DecimalMin(value="0", inclusive=false)`) y frontend. |
| Sin cantidades negativas | El servicio rechaza negativos en el conteo (`CashService.java:122-124`), pero el DTO no tiene `@Min` (`CashController.java:112`). Los movimientos ya exigen > 0. | `@PositiveOrZero` en el DTO del conteo y `min="0"` en los inputs, para que no se pueda escribir un valor negativo. Hay que reproducir el caso que reportó el dueño. |
| Resumen arriba | El bloque "Total contado / Efectivo esperado / Diferencia / Resultado" está al final (`cash-count.html:48-81`, renderizado en `cash-page.html:150`). | Moverlo arriba, en las tarjetas de la página, como en Proto (`arqueo-page.html:16-40`). |

## 3. Conciliación de datáfono y transferencias (LCV-HU-32)

Hoy La Cava no tiene conciliación por medio de pago; el backlog ya lo dejó pendiente (`04-backlog.md:140`). Proto sí la tiene.

**Cómo funciona en Proto**
- En el arqueo, el administrador digita lo **reportado** por el datáfono (cierre de lote) y por el banco (transferencias). `null` significa pendiente. Se envía en el mismo PUT del conteo (`CashController.java:151-157`, `checkReported` en `CashService.java:435-449`).
- **Esperado por medio** = suma de las ventas activas de ese medio. **Diferencia** = reportado − esperado (`CashReconciliation.java:44,52`).
- Estado por medio: Pendiente, Exacto, Faltante o Sobrante (`CashResult.java:9-31`). En el cierre, las diferencias de datáfono y transferencia quedan "Por revisar".
- El cierre se **bloquea** si hubo ventas por un medio y falta su reportado (`CashService.java:266-273`). Una diferencia no bloquea; se guarda en `cash_reconciliation`.
- Hay un listado paginado de ventas por medio para revisar, una por una (`CashController.java:116-125`).

**Qué se puede implementar en La Cava (copiar y adaptar)**
1. Migración `cash_reconciliation`, adaptada de Proto `V7__create_cash_reconciliation.sql`: (turno, medio, esperado, reportado, diferencia, estado).
2. Dominio `CashReconciliation` y `CashResult.ofReconciliation`. El esperado sale de las **facturas** (`billing`) por medio, no de `sale`.
3. Campos "Reportado datáfono" y "Reportado transferencias" en el arqueo, con diferencia y estado por medio.
4. Bloqueo del cierre si falta un reportado de un medio con movimientos.
5. Desglose por medio en el diálogo de cierre y en el informe de caja (enlaza con HU-26).
6. Listado de facturas por medio dentro del turno.
7. **Referencia de transferencia** al cobrar. Hoy solo existe `approval_code` para tarjeta (`Bill.java:41-42`). Cambia `billing` y requiere migración.

**Fuera de esta propuesta (decidir aparte)**
- Faltante a cargo de un responsable (Proto `V11`): La Cava no maneja responsable de turno.
- Montos en pesos enteros, como en Proto: La Cava usa 2 decimales (`NUMERIC(14,2)`).

## 4. Caja y cuentas frente a la demo (LCV-HU-33)

La demo separa dos páginas y eso encaja con HU-30: **Caja** (cobrar, para Admin y Cajero) y **Arqueo de caja** (turno, solo Admin). La app hoy las une en `/caja`.

| Demo | App hoy | Cambio |
|---|---|---|
| Páginas "Caja" y "Arqueo de caja" separadas (`demo/index.html:406-446`) | Una sola `/caja` (`app.routes.ts:38-40`) | Separar: `/caja` (Admin, Cajero) y `/arqueo` (solo Admin). |
| Tarjetas: Cuentas abiertas, Total por cobrar, Facturas hoy, Cobrado hoy | Solo pills con conteos (`open-accounts.html:4`, `issued-bills.html:4`) | Agregar las cuatro tarjetas. |
| Aviso "caja no abierta" con enlace a Arqueo | Botón "Abrir caja" en la misma página | Aviso con enlace a Arqueo para Admin; para Cajero solo el aviso. |
| "Ver detalle completo" en la tarjeta de cuenta | No existe | Agregar (abre el detalle de la mesa). |
| "Cobrar cuenta" en el detalle de la mesa (`demo:313`) | No existe (`table-account-dialog.html:40-45`) | Agregar (es HU-29). |
| Tabla de facturas de hoy: Número, Hora, Mesa, **Cliente**, Medio, Total, Imprimir | Lista sin cabeceras, sin Cliente (`issued-bills.html:14-32`) | Tabla con columnas y Cliente. |
| Estado del turno: Abierto / **Cerrado** / Sin apertura | Tras cerrar vuelve a "Sin apertura" (`cash-page.ts:67-72,137`) | Mostrar "Cerrado" con su resultado y el botón "Abrir nuevo turno". |
| Conteo se guarda al cambiar cada cantidad; "Limpiar conteo" también guarda | Requiere "Guardar conteo"; limpiar no guarda (`cash-count.ts:82-98`) | Mantener botón "Guardar conteo" (evita una petición por tecla) y que "Limpiar" pida confirmación. *Propuesta: no igualar la demo aquí.* |
| Formulario de movimiento: Tipo, Concepto, Valor | Tipo, Valor, Concepto | Igualar el orden de la demo. |
| Datáfono: aprobación hasta 40 caracteres; documento/NIT hasta 20 | 30 y 30 (`pay-dialog.ts:91-98`) | Igualar a la demo (40 y 20). |

Ya coinciden con la demo: modal de cobro (medios, recibido, vueltas, cliente, correo), confirmación de pago, factura de 80 mm y reimpresión.
Solo en la app, y se conservan: tiempo real por SSE, manejo de 409/422, usuario por movimiento y datos del negocio configurables.

## 5. Decisiones que requieren aprobación

1. ~~Arqueo y cierre solo para el Administrador (HU-30).~~ **Resuelto:** toda la caja es solo del Administrador; el Cajero solo cobra.
2. ~~Tipos de salida configurables (HU-25).~~ **Resuelto:** lo pidió el dueño; pasan de valor fijo a tabla con migración.
3. ~~Referencia obligatoria en transferencias al cobrar (HU-32, punto 7).~~ **Resuelto (2026-11-28):** la referencia bancaria es obligatoria al cobrar por transferencia.
4. ~~"Caja y cuentas · revisa la demo".~~ **Resuelto:** se comparó función por función (§5).
