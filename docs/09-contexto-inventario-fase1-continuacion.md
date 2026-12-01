# Contexto de continuación — Inventario Fase 1 (para Claude)

> Documento de trabajo. No es una decisión de producto nueva; recopila lo aprobado y pendiente para continuar la implementación en `feat/lcv-inventario-fase1-historial`.

## 1. Objetivo y alcance aprobado

- Implementar la Fase 1 del inventario descrita en `docs/Prompt_Agente_Inventario_La_Cava_Fase_1_actualizado.md`, usando `docs/la_cava_inventario_fase1_demo_historial_actualizada.html` solo como referencia visual/funcional.
- Alcance aprobado por el dueño (2026-11-30): extender el inventario existente por lotes FEFO (`Product`, categorías, `stock_lot`, `stock_movement`); cantidades enteras; solo productos vendibles del Menú con precio de venta real; no añadir un segundo descuento en Pedidos ni modificar `OrderService`.
- Fuera de alcance: recetas, ingredientes por plato, costos por porción, idempotencia/cancelación nuevas en Pedidos (criterios 13–14 del prompt quedan condicionados, no implementados).

## 2. Decisiones vigentes (D70–D75, `docs/05-decisiones.md`)

| Decisión | Resumen |
|---|---|
| D70 | Extender el inventario por lotes existente como única fuente de stock; conservar FEFO; sin segundo descuento en Pedidos. |
| D71 | Cantidades enteras; sin fracciones. |
| D72 | Catálogo de inventario = solo productos vendibles del Menú con precio de venta real. |
| D73 | Ajuste por conteo: delta negativo consume FEFO; delta positivo crea lote nuevo con vencimiento real obligatorio. |
| D74 | Perfil `local` de esta rama usa exclusivamente la base `lacava_inventario_fase1`; la base anterior y su `flyway_schema_history` quedan intactas; nunca ejecutar `flyway repair`. |
| D75 | Integración futura: comparar esquemas/historiales, migraciones aditivas compatibles, probar en copia de la base definitiva, verificar conservación de datos, excluir seeds de desarrollo; no tocar la base definitiva sin autorización. |

## 3. Estado actual del repositorio

- Rama: `feat/lcv-inventario-fase1-historial`, base `main` en `604b1fc`. Sin commits de la rama: todo el trabajo está en el working tree.
- Backend ya modificado y con pruebas: migración aditiva `V13__inventory_product_history.sql` (metadatos de producto/compra, categoría `description`/`active`, snapshots `previous_stock`/`new_stock`, `origin`, backfill histórico, `ADJUSTMENT_IN`, `POST /inventory/adjustments`, filtros de historial, `includeInactive`).
- Frontend ya modificado parcialmente: formularios de entrada con motivo, ajuste por conteo, historial de movimientos paginado/filtrado, metadatos de producto en Menú, categoría con descripción/activa.
- Documentación ya actualizada: `docs/02-modelo-datos.md`, `docs/03-api.md`, `docs/04-backlog.md` (LCV-HU-47), `docs/05-decisiones.md` (D70–D75), `odd/tasks/inventario-fase1-historial.md` (registro ODD completo, S1–S11, L1–L18).
- Verificación observada: backend 54 pruebas focalizadas y 479 totales pasan (`mvn.cmd verify` con Maven 3.10.1 local en `C:\Users\haper\.m2\wrapper\dists\apache-maven-3.10.1\0533dd77e4cdfed563aa13aebe806065f2920a12f2ab9be1d5ecae2042eae982\bin\mvn.cmd`); frontend 551 pruebas (`npm test`) y `npm run build` pasan.
- Pendiente de verificación: vista responsive (390/768/escritorio/1920), revisión independiente completa (el verificador no pudo crear scratch en Windows) y RED backend previo a implementación (no disponible cronológicamente).

## 4. Tarea inmediata (T5 reabierta, S11/L17)

**Problema:** `/inventario` sigue mostrando la vista vieja de lotes/temporadas/vencimientos (`frontend/src/app/features/inventory/inventory-page.html`), no la del demo.

**Corrección requerida por el dueño (verbatim en `odd/tasks/inventario-fase1-historial.md` L17):** reemplazar la vista principal por el flujo del demo:

1. **Productos (por defecto):** tarjetas tipo demo (Productos registrados / Disponibles / Stock bajo / Agotados), buscador, filtros por categoría y estado (sin filtro de temporada en la vista principal), tabla con columnas Producto, Categoría, Unidad, Existencia, Stock mínimo, Costo de compra, Lugar de compra, Estado y acciones (Movimiento, Editar).
2. **Categorías:** listado con productos asociados, estado activo/inactivo, crear/editar/activar/desactivar/eliminar según contrato existente y D72.
3. **Movimientos/Historial:** reutilizar el historial read-only paginado ya implementado.
4. Mantener accesibles como acciones secundarias: exportar CSV, tipos de salida, entradas/salidas/ajustes (FEFO, vencimiento real, motivo) y detalle de lotes.
5. No usar `localStorage`; no tocar backend ni Pedidos; los datos de ejemplo del dueño no son seed.

**Superficie de edición permitida (frontend):** `frontend/src/app/features/inventory/**` (archivos nuevos solo ahí), `frontend/src/app/features/menu/product-form.*`, `menu-page.*`, `category-dialog.*`, `products.service.ts`, `product.model.ts`. No ampliar sin consultar.

**TDD:** escribir primero pruebas RED de la nueva vista principal (tabs/columnas/tarjetas del demo presentes; encabezado y filtro de temporada de la vista vieja ausentes por defecto), observar el fallo, implementar y correr `npm test` y `npm run build` desde `frontend`.

## 5. Playwright (bloqueado, no bloquea la corrección)

- No existe skill/CLI de Playwright local (revisados `.atl/skill-registry.md`, `.claude/skills`, `~/.agents/skills`, `~/.config/opencode/skills`, `PATH`, `frontend/node_modules`).
- No ejecutar `npx`, instalar dependencias ni buscar en registros remotos sin autorización explícita del dueño de la fuente exacta (p. ej. `npx skills add <owner/skill>`).
- Mientras tanto, usar el runner Angular (`npm test`) y no afirmar verificación visual responsive.

## 6. Ejecución local

```powershell
# Backend (base aislada lacava_inventario_fase1, propietario lacava)
cd backend
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local

# Frontend
cd frontend
npm start   # puerto 4201, proxy /api -> 8081
```

- `GET /api/v1/health` debe responder `{"status":"UP","db":"UP"}`; `flyway_schema_history` debe terminar en `13 | inventory product history | success=true`.
- Backend pruebas: `.\mvnw.cmd verify` (o el `mvn.cmd` local indicado arriba) contra `lacava_test` (D3); no tocar `lacava` ni `lacava_inventario_fase1` desde las pruebas.

## 7. Reglas de seguridad y persistencia

- Nunca ejecutar `Flyway repair`, borrar tablas ni modificar la base definitiva `lacava` ni su historial sin autorización explícita.
- No enviar credenciales por chat; las credenciales locales viven en `backend/.env`.
- Sin commits, push ni despliegue remoto sin autorización; el dueño decide la entrega.

## 8. Criterios de aceptación restantes

- Criterios 1–12 y 15–17 del prompt (§7) con pruebas automatizadas; los criterios 13–14 quedan explícitamente fuera.
- Completar verificación visual responsive y, si el dueño autoriza Playwright, evidencia de viewport con esa herramienta.
- Actualizar `docs/04-backlog.md` (estado de LCV-HU-47) y `odd/tasks/inventario-fase1-historial.md` (estado de T5/T7/T10 y log) al cerrar cada tarea.
