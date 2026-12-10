# Avance de los ajustes funcionales

Referencia de alcance: `docs/plan-ajustes-funcionales.md`. Orden aprobado por el dueño: Fase 1 → Fase 3 → Fase 2 → Fase 4 → Fase 5.

| Fase | Estado |
|---|---|
| 1. Filtros por fechas | **Aprobada por el dueño (2026-12-10).** Requisitos 2.1, 2.2 y 2.3 cumplidos; referencia: commit `de0bb01` |
| 3. Inventario por unidades, porciones y shots | **Aprobada por el dueño (2026-12-10).** §2.7 y §2.8 cerrados; §2.9 parcial hasta la Fase 2 (descuento de componentes de combos). Implementada y verificada. Commits `b09f7a2`, `c77cb8d`, `f8ee591` |
| 2. Combos y componentes seleccionables | P7 aprobada (2026-12-10, alternativa A). En implementación en `feat/lcv-ajustes-f2-combos`, en dos olas: (1) configuración de combos, (2) selección en el pedido, descuento y comanda |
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
