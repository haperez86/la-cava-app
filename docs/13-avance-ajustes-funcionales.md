# Avance de los ajustes funcionales

Referencia de alcance: `docs/plan-ajustes-funcionales.md`. Orden aprobado por el dueño: Fase 1 → Fase 3 → Fase 2 → Fase 4 → Fase 5.

| Fase | Estado |
|---|---|
| 1. Filtros por fechas | **Aprobada por el dueño (2026-12-10).** Requisitos 2.1, 2.2 y 2.3 cumplidos; referencia: commit `de0bb01` |
| 3. Inventario por unidades, porciones y shots | **Aprobada por el dueño (2026-12-10).** §2.7 y §2.8 cerrados; §2.9 parcial hasta la Fase 2 (descuento de componentes de combos). Implementada y verificada. Commits `b09f7a2`, `c77cb8d`, `f8ee591` |
| 2. Combos y componentes seleccionables | P7 aprobada (2026-12-10, alternativa A). Implementada y verificada en `feat/lcv-ajustes-f2-combos` (ola 1: configuración; ola 2: selección en el pedido, descuento y comanda); **aprobada por el dueño (2026-12-10)**; validación manual local pendiente antes de la Fase 4. Completa el §2.9 |
| 4. Carta de combos | No iniciada |
| 5. Pruebas integrales | No iniciada |

## Fase 1 – Filtros por fechas

### Trazabilidad

| Requisito del plan | Cambio | Pruebas |
|---|---|---|
| §2.1 Pedidos: día actual por defecto, Desde/Hasta | `orders-page.*`, `orders.service.ts`, `order.model.ts`. Listado y contadores usan el mismo rango; el cambio de rango vuelve a la página 0; botón «Hoy». | `orders-page.spec.ts`, `orders-route.spec.ts`, `OrderListCancelIntegrationTest.f1DayAndRangeUseBogotaMidnightBoundaries` |
| §2.2 Facturas emitidas: hoy por defecto, Desde/Hasta por fecha de emisión | `issued-bills.*`, `billing.service.ts` (`billsBetween`). Las tarjetas «Facturas hoy» y «Cobrado hoy» de Caja siguen siendo del día actual con cualquier rango. | `issued-bills.spec.ts`, `cash-page.spec.ts`, `BillingIntegrationTest` (HU-18, existente) |
| §2.3 Informes: detalle del día por defecto, fecha o rango | `reports-page.*`. Por defecto `from=to=hoy`; el mes y el rango libre siguen disponibles («Ver mes completo», «Hoy»). Detalle, totales y exportaciones siguen el periodo. | `reports-page.spec.ts`, `MonthlyReportIntegrationTest` (existente) |
| Comunes: filtrado en backend, validación, zona horaria | El backend ya filtraba; no se modificó `backend/src/main`. Validación compartida en `shared/dates/date-range.ts`. Límites de día en America/Bogotá. | Prueba de borde 04:59:59Z / 05:00:00Z |

### Decisiones de implementación (sin contradecir ninguna D#)
- Pedidos acepta un extremo vacío (el backend ya lo permitía). Facturas e informes exigen ambos extremos: con uno solo, `/billing/bills` tendría una semántica ambigua y el informe ya lo exigía.
- Con un rango distinto de hoy, Caja hace una segunda petición a `/billing/bills` para las tarjetas del día.
- Textos cambiados: título de informes («Informes y cuentas»), «Quitar rango» → «Ver mes completo», vacío de pedidos («No hay pedidos en el periodo seleccionado.»).

### Verificación
- Backend `./mvnw verify`: 599 pruebas, 0 fallos.
- Frontend `npm test`: 56 archivos, 676 pruebas, 0 fallos. `npm run build`: OK (avisos de presupuesto de estilos preexistentes en `movement-history.scss` y `menu-page.scss`).
- `hu-reviewer`: sin bloqueantes.

### Pendientes y observaciones (seguimiento)
- [ ] Falta una prueba de integración nueva de `/billing/bills` sin parámetros. Hoy la cubre la prueba existente de HU-18.
- [ ] La prueba de `from > to` del backend cubre `/summary`; el listado comparte el mismo filtro.
- Cada evento SSE de pedido repite las dos peticiones de facturas cuando el rango no es hoy. Es aceptable.
- Sin despliegue. No se ejecutó ninguna migración.

## Fase 3 – Inventario por unidades, porciones y shots

Diseño aprobado: P8 en `docs/05-decisiones.md`. Cantidades enteras (D71 intacta) y unidad base por insumo (P6, alternativa A). **Sin costo por porción ni por shot, ni columnas o cálculos de costo unitario.**

### Trazabilidad

| Requisito del plan | Cambio | Pruebas |
|---|---|---|
| §2.7 Unidades y porciones (insumo, presentación, porciones de la presentación, porciones por preparación) | V20 (`product.portion_kind`, `product.portions_per_presentation`); `Product`, `ProductService`, `ProductRequests`; entrada de lote por `presentations` o `quantity`; `InventoryRow` con `presentationsAvailable` y `looseQuantity`; la porción por preparación es la cantidad entera de `recipe_line` (P6). Frontend: formulario de producto, formulario de lote, `portion-figures` en el listado de inventario (`menu-page`, modo inventario), detalle de lotes con recibido, disponible y consumido. | `ProductPortionsMigrationTest`, `ProductPortionsIntegrationTest`, `PortionsInventoryIntegrationTest`, specs de `product-form`, `lot-in-form`, `portion-figures`, `lot-detail`, `menu-page` |
| §2.8 Shots (licor, presentación, shots por unidad, disponibles y consumidos, shots por producto) | Mismo mecanismo con `portion_kind = SHOT`. Los shots por botella los configura el dueño; no se calculan desde ml. Un shot vendido es un producto sin stock con receta «1 × licor». | `OrderPortionsIntegrationTest` (venta de shots), specs de frontend |
| §2.9 Descuento automático | Sin cambios en `OrderService.create`, `InventoryService.consume/returnToLots`, FEFO, `@Version`, `Idempotency-Key` ni `order_item_lot`. **Parcial**: los componentes seleccionables y fijos de combos pertenecen a la Fase 2. | `OrderPortionsIntegrationTest`, `PortionsConfigRaceIntegrationTest` |
| Salvaguardas aprobadas | 422 al convertir un producto con existencias, movimientos o recetas; 422 al cambiar o quitar tipo o razón con movimientos o existencias (también shots); reenvío idéntico permitido; lock pesimista de producto en la edición. | `ProductPortionsIntegrationTest`, `ProductPortionsGuardIntegrationTest`, `PortionsConfigRaceIntegrationTest` |

### Pruebas obligatorias del dueño
Entrada por presentaciones y por cantidad directa sin mezclar, consumo por porciones y por shots, FEFO entre lotes, cancelación al lote original una sola vez, carrera por las últimas porciones (5 rondas con 2 hilos), reintento con `Idempotency-Key`, bloqueo de modificaciones de equivalencia, regresión de productos sin porciones e integridad Σ lotes = Σ movimientos: todas cubiertas. Además, 3 pruebas de concurrencia de la edición del producto frente a entrada y venta, y 3 de huecos del guard (`tracksStock=false`, producto con `initialLot`, lote en 0 con movimientos).

### Verificación
- Backend `./mvnw verify`: 635 pruebas, 0 fallos (629 + 6 nuevas de la ronda de correcciones). Las 6 clases de porciones se volvieron a ejecutar por separado: en verde.
- Frontend `npm test`: 58 archivos, 701 pruebas, 0 fallos. `npm run build`: OK (avisos de presupuesto de `menu-page.scss` y `movement-history.scss`, preexistentes).
- `hu-reviewer` adversarial (puntos de alto riesgo: migración y concurrencia): sin bloqueantes de código. Su único bloqueante era la documentación (`02`, `03`, `05`), ya actualizada.

### Decisiones de implementación
- En `PUT`, tipo y razón ausentes equivalen a quitar la configuración. El frontend siempre los reenvía.
- Errores de forma (tipo inválido, solo uno de los dos campos, razón `<= 0`, `quantity` y `presentations` juntos o ausentes): 400. Reglas de negocio: 422.
- `ReceiveLotRequest.quantity` deja de ser `@NotNull`; el servicio valida que venga uno de los dos.
- El componente `portion-figures` se conectó en `menu-page` porque la tabla de Inventario es `menu-page` en modo inventario y se alimenta de `/products`, no de `/inventory`.

### Cierre y pendientes antes de producción
Fase 3 aprobada por el dueño el 2026-12-10, con los resultados anteriores como satisfactorios. **Esta aprobación no autoriza ningún despliegue.**

Pendientes antes de producción:
- [ ] Probar la migración V20 sobre una copia de la base de datos de producción (D75).
- [ ] Validación manual de la interfaz: listado de inventario, entrada de lotes y detalle de existencias.
- [ ] Limitación documentada: el CSV de inventario (módulo `reports`) no incluye porciones ni presentaciones; no estaba en la superficie autorizada.
- [ ] Pendientes menores de pruebas de la Fase 1 (ver su sección).

Restricción vigente: con movimientos o existencias, la equivalencia y el tipo no pueden modificarse (422). Un procedimiento controlado y auditable para cambiarlos queda como trabajo futuro.

### Otros pendientes y observaciones (seguimiento)
- [ ] Combos con componentes fijos y seleccionables, y preparaciones reutilizables (Fase 2). Depende de aprobar P7.
- [ ] Procedimiento controlado y auditable para cambiar la equivalencia de un producto con historial (hoy se bloquea con 422).
- [ ] Datos de ejemplo del perfil `local` sin insumos de porciones o shots (Definition of Done de `CLAUDE.md`); se propone cargarlos al preparar la Fase 4.
- Sin despliegue. La migración V20 no se ha ejecutado en producción; se prueba primero sobre una copia de la base (D75).

## Fase 2 – Combos y componentes seleccionables

Diseño aprobado: P7 (alternativa A) en `docs/05-decisiones.md`. `RecipeService` no se modificó y no hay sistema general de sub-recetas.

### Trazabilidad

| Requisito del plan | Cambio | Pruebas |
|---|---|---|
| §2.4 Componentes fijos y seleccionables; opciones configuradas por combo, nunca derivadas del inventario | V21 (`combo_component`, `combo_option_group`, `combo_option`); `ComboService`, `ComboController` (`GET/PUT /products/{id}/combo`, solo ADMIN); editor `combo-editor` en el formulario de producto | `ComboIntegrationTest`, `ComboMigrationTest`, `combo-editor.spec.ts`, `product-form.spec.ts` |
| §2.5 «Cerveza y tapa»: el pedido conserva la referencia elegida y el inventario descuenta la realmente seleccionada y los componentes fijos | V22 (`order_item_selection`); `selections` en `POST /orders`; `GET /combos/{id}/options`; aplanado de la demanda en `OrderService.create`; selector en `order-dialog` | `OrderComboIntegrationTest`, `order-dialog.spec.ts` |
| §2.6 Preparaciones reutilizables (tabla de quesos): venta individual, uso en varios combos, sin duplicar su definición | La preparación es un producto con receta plana (P6, insumos en porciones por P8); el combo la referencia como componente u opción | `OrderComboIntegrationTest` (`sameTapaAloneAndInTwoCombos`), `ComboIntegrationTest` (`sharedPreparationAcrossCombos`) |
| §2.9 Descuento automático (parte de combos) | Componentes fijos y opción elegida se aplanan por (ítem, producto consumido) antes de repartir lotes; un `consume` por producto, FEFO y bloqueos ordenados sin cambios; devolución al lote exacto; selecciones en el hash de `Idempotency-Key` | `twoComponentsShareIngredientAndCancelReturnsExact`, `raceForLastUnits`, `idempotencyIncludesSelections`, `OrderCanonicalItemsTest` |

Decisiones del dueño cumplidas: combo con composición xor receta propia (422 en ambos sentidos, sin tocar `RecipeService`: la guarda de receta vive en `GuardedRecipeService`/`RecipeController`); componentes y opciones solo productos vendibles y no combos; una línea con cantidad N repite la selección y selecciones distintas van en líneas separadas; selecciones guardadas con nombres copiados, visibles en el detalle del pedido, el tablero de preparación, la comanda impresa y las vistas del mesero; la factura no se toca.

### Pruebas obligatorias del dueño
Creación y edición de combos, componentes fijos, grupos de opciones, selección al tomar el pedido, validación de opciones permitidas, preparaciones reutilizadas en varios combos, venta individual, líneas separadas con selecciones distintas, visualización en comanda, descuentos correctos, cancelación y devolución, idempotencia, concurrencia y conservación del funcionamiento de los combos actuales (`comboWithoutCompositionSellsAsBefore`): cubiertas. La prueba específica de dos componentes de un mismo combo con el mismo insumo es `twoComponentsShareIngredientAndCancelReturnsExact` (suma por (ítem, insumo), sin repetir (ítem, lote), cancelación exacta una sola vez).

### Verificación
- Backend `./mvnw verify`: **653 pruebas, 0 fallos**, 73 clases (total leído de `target/surefire-reports`).
- Frontend `npm test`: 61 archivos, 741 pruebas, 0 fallos. `npm run build`: OK (avisos de presupuesto de `menu-page.scss` y `movement-history.scss`, preexistentes).
- Revisión adversarial de la ola 1 y de la ola 2 (puntos de alto riesgo: formato persistido y concurrencia): sin bloqueantes de código. El único bloqueante, la documentación (`02`, `03`, `05`), quedó resuelto.
- **Corrección de cifras:** los agentes informaron 658 y 685 pruebas de backend sumando cifras a mano; el total leído de los informes de surefire es el de arriba. El 635 que se informó en la Fase 3 también pudo estar inflado por informes antiguos acumulados en `target/`. No hay pruebas eliminadas ni desactivadas (`@Disabled` = 0; ningún `@Test` quitado respecto de `HEAD`).

### Decisiones tomadas durante la implementación (2a y 2b confirmadas por el dueño el 2026-12-10)
- (2a) Pasar `sellable=false` a un producto que es componente u opción de un combo, o a un combo con composición, da 422. Desactivarlo (`setActive(false)`) sigue permitido.
- (2b) Un componente fijo u opción elegida no pedible (inactivo, no vendible o fuera de temporada) rechaza el pedido completo con 422, sin pedido parcial. Mientras un componente esté retirado, el combo no se puede pedir.
- Las escrituras de composición y de receta toman bloqueo pesimista de las filas de producto, ordenadas por id (carrera entre dos PUT cruzados cerrada y probada).
- Ventana aceptada: `OrderService.create` lee la composición sin bloqueo (ver P7 §6).

### Excepciones de superficie y observaciones
- Una línea de `frontend/src/styles.scss` (`@use 'styles/order-combo';`) quedó fuera de la superficie autorizada; el parcial evita pasar el presupuesto de `order-dialog.scss`.
- `ComboService` depende de `InventoryService` solo para calcular `orderable`.
- Incidentes de proceso, sin efecto en el resultado: una instrucción de backend llegó al agente equivocado y se aplicó sin compilar (se revisó, corrigió un `NullPointerException` en `lockProducts` y se probó); un agente hizo `git stash`/`pop` breve (se comprobó que no se perdió nada).

### Pendientes y observaciones (seguimiento)
- [ ] Probar V21 y V22 (y V20) sobre una copia de la base de producción antes de cualquier despliegue (D75).
- [ ] Validación manual de la interfaz: editor de combos, selector al tomar el pedido, detalle, tablero y comanda.
- [ ] Fase 4: configurar los ocho combos (componentes, opciones, categorías, precios) con productos reales; hoy los ocho siguen vendiéndose sin composición.
- [ ] `order_item_selection.option_name` es `varchar(120)` y `order_item.product_name` `varchar(60)`: alinear en una migración futura, sin editar V22.
- [ ] El diálogo de pedido cachea las opciones de un combo mientras está abierto; si el administrador las cambia, el backend responde 422 con mensaje claro.
- [ ] La factura no muestra selecciones (fuera de alcance de esta fase).
- Sin despliegue. Ninguna migración se ha ejecutado en producción.

### Validación manual local de la Fase 2 (2026-12-10) – parte por API

Entorno: base local `lacava` recreada (respaldo previo en `~/lacava-backup-antes-f2.dump`, no versionado), Flyway V1 a V22, backend en 8081, seeder del perfil `local`. Recorrido scriptado contra la API real (sin mocks); la parte visual queda para el dueño.

| Paso del dueño | Resultado |
|---|---|
| 1-4 Configurar un combo con componente fijo y grupo «Cerveza» con dos cervezas | OK (`PUT /products/{id}/combo`; `GET /combos/{id}/options` devuelve componente y 2 opciones) |
| 5 Pedido eligiendo opciones (Club ×2, Poker ×1 en líneas separadas) | OK (201) |
| 6 Detalle del pedido | OK: cada línea trae su selección («Cerveza: Club Colombia») |
| 7 Tablero de preparación | OK: las selecciones llegan en los datos de cocina |
| 8 Descuentos | OK: 3 tapas → queso −6, jamón −3; Club −2, Poker −1 |
| 9 Preparación que también se vende sola | OK: tapa sola → queso −2, jamón −1; combo con tabla + tapa ×2 (insumo compartido) → queso −10, jamón −2 |
| 10 Cancelación | OK: devolución exacta (queso +6, jamón +3, Club +2, Poker +1); segunda cancelación 409; cancelar el combo de insumo compartido devuelve 10 de queso |
| Extra | Idempotencia con la misma clave: un solo descuento. Sin selección o con opción de otro grupo: 422 en español. 2a: `sellable=false` en opción, componente o combo con composición: 422. 2b: componente desactivado rechaza el pedido sin descontar nada; al reactivarlo el combo vuelve a venderse |

**No cubierto (requiere ojos humanos):** el selector del diálogo de pedido en el celular (390 px), la impresión de la comanda de 80 mm y la presentación visual del editor de combos.

Observaciones:
- El seeder `local` no crea mesas fijas (solo cuentas de cliente) y `docs/02-modelo-datos.md` (§ datos de ejemplo) cita cifras antiguas (11 productos, 12 mesas, 3 facturas; real: 8 productos, 9 cuentas, 5 facturas). Pendiente de corregir en la Fase 4, que ajusta los datos de ejemplo.
- La base local quedó con datos de prueba: insumos «Queso manchego» y «Jamon serrano», «Tapa espanola», «Tabla mini de quesos», cervezas «Club Colombia» y «Poker», mesa 91, y los combos «Cerveza + Tapa española» y «Copa de vino + Tabla mini…» con composición de prueba. No es la configuración real de la carta (Fase 4).
