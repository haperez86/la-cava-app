# Avance de los ajustes funcionales

Referencia de alcance: `docs/plan-ajustes-funcionales.md`. Orden aprobado por el dueño: Fase 1 → Fase 3 → Fase 2 → Fase 4 → Fase 5.

| Fase | Estado |
|---|---|
| 1. Filtros por fechas | **Aprobada por el dueño (2026-12-10).** Requisitos 2.1, 2.2 y 2.3 cumplidos; referencia: commit `de0bb01` |
| 3. Inventario por unidades, porciones y shots | Diseño P8 presentado en `docs/05-decisiones.md`; pendiente de aprobación. Sin código ni migraciones |
| 2. Combos y componentes seleccionables | No iniciada. Depende de aprobar P7 en `docs/05-decisiones.md` |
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
