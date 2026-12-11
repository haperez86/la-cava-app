# Avance de los ajustes funcionales

Referencia de alcance: `docs/plan-ajustes-funcionales.md`. Orden aprobado por el dueño: Fase 1 → Fase 3 → Fase 2 → Fase 4 → Fase 5.

| Fase | Estado |
|---|---|
| 1. Filtros por fechas | **Aprobada por el dueño (2026-12-10).** Requisitos 2.1, 2.2 y 2.3 cumplidos; referencia: commit `de0bb01` |
| 3. Inventario por unidades, porciones y shots | **Aprobada por el dueño (2026-12-10).** §2.7 y §2.8 cerrados; §2.9 parcial hasta la Fase 2 (descuento de componentes de combos). Implementada y verificada. Commits `b09f7a2`, `c77cb8d`, `f8ee591` |
| 2. Combos y componentes seleccionables | P7 aprobada (2026-12-10, alternativa A). Implementada y verificada en `feat/lcv-ajustes-f2-combos` (ola 1: configuración; ola 2: selección en el pedido, descuento y comanda); **aprobada por el dueño (2026-12-10)**; validación manual local pendiente antes de la Fase 4. Completa el §2.9 |
| 4. Carta de combos | **Cerrada por el dueño (2026-12-10) con alcance parcial.** Combos 1, 2 y 8 configurados y validados con datos de desarrollo; combos 3 a 7 pendientes de datos reales. Ver «Cierre de la Fase 4» |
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

### Corrección de integridad: un miembro de combo no puede pasar a la categoría Combos
- **Hallazgo:** por `PUT /products/{id}` se podía mover a «Combos»/«Combo» un producto que ya era componente fijo u opción de un combo; quedaba un combo dentro de otro combo (la regla de no anidar solo se validaba al configurar el combo).
- **Regla:** `ProductService.update` responde 422 (`ComboService.MEMBER_CANNOT_BE_COMBO`) si la categoría cambia a Combos (`ComboCategory.isCombo`) y `combos.isMember(id)` (componentes y opciones, de uno o varios combos). Solo bloquea el CAMBIO (`sameCategory`): un miembro que ya estaba en Combos como dato histórico se puede seguir editando mientras no cambie de categoría. Aplica a la API, no solo al formulario.
- **Pruebas** (`ComboHardeningIntegrationTest`): S2.1 componente fijo → 422 y composición/categoría intactas; S2.2 opción de grupo → 422; S2.3 miembro de varios combos → 422 y ambas composiciones intactas; S2.4 el miembro pasa a otra categoría (200); S2.5 un producto sin combos pasa a Combos (200); S1 miembro histórico ya en Combos se edita sin cambiar de categoría (200).
- **Concurrencia (revisada, sin hueco):** `update` toma `PESSIMISTIC_WRITE` sobre la fila del producto antes de leerla (`ProductService.update` → `InventoryService.lockFootprint` → `lockProduct`, `InventoryService.java:171,481`); `ComboService.replace` bloquea combo y miembros con `lockAllByIdOrderById` en orden ascendente (`ComboService.java:285-291`, `ProductRepository.java:40-43`). Ambos compiten por la misma fila del miembro, así que se serializan. Si gana `update`, `replace` espera y luego `byId`/`requireMember` leen la categoría ya confirmada (`ComboService.java:305,357`; la transacción arranca con contexto de persistencia nuevo y la lectura posterior al bloqueo es READ COMMITTED). Si gana `replace`, `update` espera en el bloqueo y `isMember` (consulta posterior) ve la composición confirmada. No hay inversión de orden de bloqueo (`update` toma una sola fila). Desde el cierre del hueco de categorías, `update` toma antes la fila de la categoría destino (categoría→producto, ver más abajo); la carrera update-vs-rename tiene prueba (Cat-S4).
- **Camino de categorías (cubierto):** `CategoryService.update` (usado también por `rename`; único endpoint `PUT /categories/{id}`) responde 422 (`CategoryService.CATEGORY_HAS_COMBO_MEMBERS` + nombres, máx. 5) si el nombre nuevo cumple `ComboCategory.matches` (misma regla, sin duplicar normalización), el anterior no, y la categoría contiene algún producto que es componente fijo u opción de un combo (una sola consulta `ProductRepository.findComboMemberNamesByCategoryId`, sin N+1; sin migración). Renombrar a un nombre que no es de combo, o una categoría sin miembros, sigue permitido; si la categoría ya se llamaba Combos solo cambia descripción/activo sin bloqueo.
- **Pruebas** (`ComboHardeningIntegrationTest`): Cat-S2.1 componente fijo → 422 y composición/nombre intactos; Cat-S2.2 opción de grupo con «CÓMBO» (singular, acentos y mayúsculas) → 422; Cat-S2.3 miembros de varios combos → 422 y ambas composiciones intactas; Cat-S2.4 categoría sin miembros → Combos (200); Cat-S2.5 con miembros → nombre no combo (200); Cat-S2.6 camino de `update` con descripción/activo: bloquea el nombre nuevo de combo y no bloquea si ya se llamaba Combos; Cat-S3 carrera rename vs `replace` (8 rondas, siempre 200+422 y ningún miembro termina en Combos). RED verificado: Cat-S2.1, 2.2, 2.3 y 2.6 fallaban (200) antes del cambio.
- **Concurrencia (categorías):** antes de comprobar miembros, `CategoryService.guardComboRename` (`CategoryService.java`) bloquea con `PESSIMISTIC_WRITE` las filas de producto de la categoría en orden ascendente de id (`ProductRepository.lockAllByCategoryIdOrderById`), el mismo orden que `ComboService.lockProducts` (`ComboService.java:287-293`) y que `ProductService.update` (una sola fila, `ProductService.java:183`), por lo que no hay inversión de orden ni interbloqueo. Si gana `rename`, `replace` espera, relee la categoría ya confirmada («Combos») y rechaza con su 422 existente (`requireMember`); si gana `replace`, el chequeo posterior al bloqueo ve la composición confirmada y `rename` responde 422.
- **Hueco residual, CERRADO:** un `ProductService.update` que MUEVE un miembro hacia una categoría C mientras C se renombra a Combos no compartía fila bloqueada con `rename`. Ahora el **orden de bloqueo global del menú es CATEGORÍA primero, PRODUCTOS después en id ascendente**: `CategoryService.update` bloquea su propia fila (`CategoryRepository.findByIdForUpdate`, `PESSIMISTIC_WRITE`) antes de `guardComboRename` (que luego bloquea los productos en id asc); `ProductService.update` bloquea SIEMPRE la categoría destino (`CategoryService.lockForUpdate(data.categoryId())`, sin condicionarlo a «cambió de categoría») ANTES de `inventory.lockFootprint(id)`. Una categoría inexistente no falla en el bloqueo: `requireForAssignment` responde el mismo 422/mensaje de siempre. Si gana `rename`, el update del miembro espera, ve «Combos» y responde 422 (`MEMBER_CANNOT_BE_COMBO`); si gana el update, `rename` espera, encuentra al miembro en C y responde 422. `ComboService.replace` no toma bloqueos de categoría (solo productos asc) y `create`/`setActive` no bloquean categoría (no hay camino producto→categoría). Prueba **Cat-S4** (`ComboHardeningIntegrationTest`): carrera real mover-miembro-a-C vs renombrar-C-a-Combos, 8 rondas, siempre 200+422, el nombre de C coincide con el ganador, ningún miembro termina en Combos y las rondas terminan (timeout de 30 s, sin interbloqueo). RED verificado: sin el bloqueo en `ProductService.update` la prueba falló en 2 de 2 ejecuciones (ambos 200 en la ronda 6 y la 2); con el bloqueo pasa.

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

### Ronda de correcciones visuales de la Fase 2 (2026-12-10)

Origen: validación visual en Chrome (390 px y 1280 px) del selector de combos, la comanda de 80 mm y el editor de combos. Solo frontend; sin cambios de modelo de datos, migraciones, inventario ni decisiones. Pendiente de commit hasta la aprobación del diff por el dueño.

| # | Hallazgo | Corrección | Archivos |
|---|---|---|---|
| 1 | El selector de opciones del combo se abría fuera de la vista en pantallas bajas | Scroll automático al selector (`scrollIntoView`, sin animación con `prefers-reduced-motion`); el error de carga de opciones también se muestra en la fila | `orders/order-dialog.ts`, `.html` |
| 2 | «Iniciar preparación» se veía recortado en tarjetas angostas | Las acciones de la tarjeta envuelven el texto y ocupan el ancho disponible | `kitchen/kitchen-page.scss` |
| 3 | «Mesa 0» en pedidos de cuentas de cliente | `kitchenAccount()`: «Mesa N» solo con mesa fija; con ticket muestra «Ticket N · Nombre». La comanda impresa dice «Cuenta: …» en tickets y «Mesa: N» sin cambios en mesas fijas | `kitchen/comanda-ticket.ts`, `kitchen-page.html`, `kitchen-page.ts` |
| 4 | Nombre del combo truncado con «…» a 390 px | Se permite el salto de línea (`white-space: normal`, `overflow-wrap: anywhere`) | `orders/order-dialog.scss` |
| 5 | Casilla «Disponible» desalineada | `.field-check` en línea, como en `product-form` | `menu/combo-editor.scss` |
| 6 | El editor ofrece combos como componentes | `isComboMemberCandidate()` excluye el propio producto, los no vendibles y los combos con composición (`comboConfigured`, la misma definición del backend). El 422 del backend se mantiene | `menu/combo-editor.ts` |

**Limitación del punto 6 (decisión pendiente del dueño):** un combo *todavía sin composición* no se distingue de una preparación con receta (ambos: vendible y sin control de existencias), por lo que sigue apareciendo en el desplegable; si se elige, el backend responde 422. Resolverlo del todo exige un campo nuevo en el listado de productos (p. ej. `isCombo` o `hasRecipe`), es decir, un cambio de API que no se hizo.

**Fuera de la superficie aprobada (no tocados):** `core/layout/waiter-bell.html` (líneas 40 y 73) y `features/tables/ready-orders.html` (línea 9) siguen mostrando «Mesa {{ tableNumber }}», que para un ticket sería «Mesa 0».

Verificación: `npm test` 61 archivos / 750 pruebas, 0 fallos (+9 respecto de antes de la ronda); `npm run build` OK con los dos avisos de presupuesto preexistentes (`menu-page.scss`, `movement-history.scss`). Backend sin cambios, no se ejecutó. Repetición visual: selector con scroll automático y nombre completo a 390 px sin desbordamiento; tarjeta y comanda de 80 mm con «Cuenta: Ticket 10 · Validación visual F2» (301/301 px); botones de la tarjeta completos; casilla alineada; el editor conserva la composición de «Cerveza + Tapa española» (Tapa ×1; grupo «Cerveza» con Club Colombia y Poker).

#### Ampliaciones autorizadas por el dueño a la ronda (2026-12-10)

Se distinguen de los seis puntos originales de la ronda (arriba). Siguen sin commit hasta la aprobación final.

**A. Campo `isCombo` (backend + frontend).** `isCombo` se agrega a la respuesta de producto; se calcula con la categoría («Combos»/«Combo», sin acentos ni mayúsculas, regla única en `menu/domain/ComboCategory`), sin columna ni migración y sin consultas nuevas. El editor de combos excluye todo producto `isCombo`, aunque aún no tenga composición (con esto se cierra la limitación del punto 6 original). `ComboService.requireMember` rechaza con 422 (mismo mensaje, «no se admiten combos dentro de combos») a cualquier producto de la categoría Combos como componente u opción; la comprobación por composición se mantiene. Pruebas: `ComboHardeningIntegrationTest` (+3: `isComboFollowsCategory`, `comboCategoryMemberIsRejectedEvenWithoutComposition`, `isComboHasBoundedQueries`). Backend: 690 pruebas, 0 fallos (leído de los atributos `tests` de los XML de `target/surefire-reports`; la cifra 656 anotada antes era un error de suma: el `.txt` de `InventoryViewIntegrationTest` reporta 0 aunque su XML trae 34 pruebas). Tras la corrección de integridad de categoría: 696 pruebas, 0 fallos. Tras el camino de categorías (7 pruebas nuevas: Cat-S2.1 a Cat-S2.6 y Cat-S3): 703 pruebas, 0 fallos, 0 errores (referencia previa). Tras Cat-S4 (carrera mover miembro vs renombrar categoría) y `./mvnw clean verify` desde estado limpio: **704 pruebas, 0 fallos, 0 errores, 0 omitidas** (73 XML de Surefire, BUILD SUCCESS, 14 min 43 s), cifra vigente (suma de los atributos `tests` de los XML; `./mvnw verify` BUILD SUCCESS).

**B. Tickets en las demás vistas.** Formateador compartido `features/orders/order-account.ts` (`orderAccount`), usado por Preparación, «Pedidos listos» y la campana del mesero (`kitchenAccount` queda como alias). La notificación no trae el nombre de la cuenta; para tickets (`tableNumber === 0`) la campana consulta el pedido una vez por `orderId` (`GET /orders/{id}`, caché) y mientras carga o si falla oculta la etiqueta, nunca «Mesa 0». No se amplió la API de notificaciones. Fuera de la superficie inicial: `features/orders/orders.service.ts` (+`get(id)`).

**Hallazgo:** `features/tables/ready-orders` («Pedidos listos») solo se monta desde `waiter-tables`, que ninguna ruta usa (las mesas fijas están ocultas para todos los roles, ver `tables-page.ts`). El cambio queda cubierto por pruebas unitarias, pero la pantalla no es alcanzable hoy en la interfaz. **Decisión del dueño (2026-12-10): se conservan las correcciones de `ready-orders` y `waiter-bell`; no se retira ese código.** Su validación visual queda pendiente hasta que exista una ruta accesible desde la interfaz.

**Datos de prueba locales:** los productos de prueba (insumos, Tapa, Tabla, Club Colombia, Poker) se movieron por la API a la categoría «Preparaciones y bebidas»; en «Combos» solo quedan los combos, requisito para que el editor los ofrezca como componentes.

**Verificación visual adicional (390 px y 1280 px):** tablero con estados Pendiente y Listo («Reenviar aviso»); cuenta del mesero con «Listo» y «Entregado»; campana con «Ticket 10 · Validación visual F2» y «Mesa 91»; sin «Mesa 0» en ninguna pantalla revisada. Tras reiniciar el backend: `GET /products` entrega `isCombo` (true en los 8 combos de la carta y en los de prueba de la categoría Combos; false en el resto); el editor de «Bebida de temporada» (combo sin configurar) ofrece solo Club Colombia, Poker, Tabla mini de quesos y Tapa espanola, ningún combo; el backend responde 422 («es un combo: no se admiten combos dentro de combos») al intentar guardar como componente u opción un combo sin composición; la composición de «Cerveza + Tapa española» quedó intacta. Con esto la verificación visual de la ronda queda completa.

#### Cierre de datos de prueba de la ronda (2026-12-10)

Por orden del dueño se cancelaron los pedidos #13 (Ticket 10: Cerveza + Tapa española con Club Colombia y con Poker) y #11 (Mesa 91: Tapa) con `POST /orders/{id}/cancel` (flujo normal; ambos estaban `PENDING`, HTTP 200, estado `CANCELLED`). Los pedidos #15 y #16 se conservan en `READY`, sin cambios de estado (decisión del dueño).

Devolución de existencias (cantidades por lote; los movimientos `ORDER_CANCEL_RETURN` del historial confirman lote y cantidad; el «antes» se reconstruye como después menos lo devuelto):

| Insumo / producto | Lote | Antes | Devuelto | Después | De qué pedido |
|---|---|---|---|---|---|
| Queso manchego | 1 | 9 | +6 | 15 | #13 (+4: 2 tapas) y #11 (+2) |
| Jamón serrano | 2 | 1 | +3 | 4 | #13 (+2) y #11 (+1) |
| Club Colombia | 3 | 7 | +1 | 8 | #13 |
| Poker | 4 | 8 | +1 | 9 | #13 |

Los lotes 5 a 8 (misma cantidad inicial, sin uso) no cambiaron: la devolución fue a los lotes originales de la distribución FEFO, no a otros. La captura automática de «antes» falló por un nombre de campo equivocado en el script de verificación (`quantityAvailable`); por eso el «antes» es reconstruido y no medido.

### Marca «requiere receta» (D83, V23)

**Qué.** `product.requires_recipe` (boolean, default `false`, migración aditiva V23) con `CHECK` `NOT (requires_recipe AND tracks_stock)`. Se expone como `requiresRecipe` en alta, edición y respuesta de producto.

**Por qué.** Evitar que se venda una preparación a la que el dueño aún no le configuró receta (el pedido no descontaría insumos), sin bloquear los productos sin control de existencias que legítimamente no tienen receta (D82). La marca la decide el dueño; no se infiere por `tracks_stock`, categoría, nombre ni existencia de receta.

**Reglas.** Solo con `tracksStock=false` y nunca en un combo (422). Con la marca y sin líneas de receta, `POST /orders` responde 422 sin guardar ni consumir nada, para línea directa, componente fijo y opción elegida (las no elegidas no bloquean). `GET /combos/{id}/options` marca `orderable=false` la opción marcada sin receta. Borrar la receta sigue permitido; el producto deja de venderse hasta que tenga una de nuevo.

**Pruebas.** `OrderRequiresRecipeIntegrationTest` (venta con receta, sin receta, receta eliminada, sin marca, opción elegida y no elegida, componente fijo, histórico con cancelación a los mismos lotes, `orderable`) y `ProductRequiresRecipeIntegrationTest` (V23 con default y CHECK, productos existentes en `false`, reglas de marcado, conservar el valor al editar, la receta no cambia la marca).

**Límites.** No se marcó ningún producto existente ni se tocaron recetas, precios o composiciones. Marcar es una acción explícita del dueño (la pantalla de edición va en un encargo de frontend aparte). Configurar una composición sobre un producto ya marcado no está bloqueado por esta mejora: si ese producto se vende como línea y no tiene receta propia, no se vendería.

## Cierre de la Fase 4 – Carta de combos (2026-12-10)

**Decisión del dueño:** con tres combos configurados y validados se da por cerrada la Fase 4. **Alcance real: 3 de 8 combos.** No es una carta comercial completa.

### Qué quedó hecho
- Mejoras previas, ya confirmadas: estado «Inactivo» y «Fuera de temporada» en el editor de combos (`11eb40a`) y marca `requires_recipe` (D83, V23, `919c7f0`).
- Combos configurados en la base local **con datos ficticios de desarrollo** (productos y lotes con prefijo «DEV», precios y recetas provisionales, descripciones «DEV (Fase 4)»):

| Combo | Composición | Productos nuevos (IDs) |
|---|---|---|
| 8 Alternativa sin alcohol ($13.000) | Grupo «Soda Hatsu» (3 sodas) y grupo «Bocado a tu elección» (Tapa española, Mini choripán, Patacones, Arepitas, Tabla mini de quesos) | 3 sodas (26-28), 3 preparaciones (29-31), 9 insumos (17-25) |
| 1 Copa de vino ($15.000) | Tabla mini de quesos fija y grupo «Vino» (3 referencias por porciones, 5 copas por botella ficticias); sin Tapa española | 3 vinos (32-34) |
| 2 Cerveza ($15.000) | Tapa española fija y grupo «Cerveza» (3 referencias DEV, en lugar de Club Colombia y Poker, que siguen en el catálogo) | 3 cervezas (35-37) |

- Productos reutilizados sin duplicar: Tapa española (14) y Tabla mini de quesos (11), ambos con `requires_recipe=true` y su receta provisional (la tabla solo lleva queso; faltan frutas, charcutería y frutos secos).
- Validaciones por API en cada combo: combo activo, miembros pedibles, 422 sin selección, venta individual de todos los miembros, total exacto del combo, descuento de la porción o unidad elegida y de los insumos de las preparaciones, cancelación con devolución a los mismos lotes, y pedidos, lotes y otros combos históricos idénticos. Comprobación visual con Playwright a 390 px de los selectores de los combos 1 y 8 y de los editores.
- Respaldos locales previos a cada paso en la carpeta del usuario (`lacava-backup-antes-f4-*`).

### Pendiente (no cerrado)
1. **Combos 3, 4, 5, 6 y 7** sin composición. Necesitan: bebidas de temporada iniciales (3); sangría, cuba libre, guaro tropical y vino caliente como preparaciones con receta e insumos (4 a 7).
2. **Datos reales.** Todo lo «DEV» (sodas, vinos, cervezas, insumos, recetas, precios y la equivalencia de copas por botella) es ficticio y **no** debe cargarse en producción. Faltan referencias, precios individuales, recetas, rendimientos y lotes reales.
3. **Etiquetas comerciales** (Vino, Cerveza, Cócteles, Sin alcohol): sin campo ni decisión de modelo; pendiente de aprobación.
4. **Producción:** no se cargó nada. `MenuInitializer` solo crea los 8 combos vacíos; no hay importador de productos, recetas ni lotes.
5. Recetas provisionales de Tapa española (14) y Tabla mini de quesos (11) por revisar comercialmente.
6. Pedidos de prueba #17 a #22 cancelados y datos `DEV` quedan en la base local `lacava`; la guarda de «composición sobre un producto ya marcado» no se implementó (ver D83).
