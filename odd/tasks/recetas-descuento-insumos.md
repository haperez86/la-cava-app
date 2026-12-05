# Fase de Recetas y Descuento de Insumos
Objetivo: descontar del inventario los insumos de la receta de una preparación al crear el pedido, reutilizando `InventoryService.consume`.
Rama: `feat/lcv-recetas-descuento-insumos` · entrega: `ask-on-risk` · pruebas: backend `./mvnw verify` (un solo verify a la vez, `lacava_test` compartida); frontend `npm test` y `npm run build`.
Fuente de verdad: `docs/05-decisiones.md`, propuesta **P6** (aprobada por el dueño el 2026-12-05) y plantilla `docs/12-insumos-recetario.md`.

## Specs

- **S1** — Migración V19 aditiva: tabla `recipe_line` (`id`, `product_id` FK a `product`, `ingredient_id` FK a `product`, `quantity` entero > 0, `UNIQUE (product_id, ingredient_id)`, `product_id <> ingredient_id`). No toca tablas ni columnas existentes. Sin cabecera de receta: la receta de un producto son sus líneas.
- **S2** — Recetas planas, sin sub-recetas: un insumo no puede tener receta propia. El insumo debe tener `tracks_stock = true`. Una preparación con receta debe tener `tracks_stock = false`: crear una receta sobre un producto con `tracks_stock = true`, o activar el control en uno con receta → 422. La línea no lleva unidad propia: usa la `controlUnit` del insumo; sin conversiones; cantidades enteras (D71).
- **S3** — API solo ADMIN: `GET /products/{id}/recipe` y `PUT /products/{id}/recipe` (reemplaza todas las líneas; lista vacía = quitar la receta). Editor de receta en el formulario de producto del Menú. Sin estado «validada» aparte: una receta está configurada cuando se guarda.
- **S4** — Un producto sin receta se sigue vendiendo exactamente como hoy, sin descontar ingredientes (D82).
- **S5** — El consumo ocurre en la creación del pedido, en la misma transacción y con el mismo `InventoryService.consume` (sin segundo descuento, sin saldo paralelo; D10, D70). La demanda de insumos (cantidad del ítem × cantidad de la línea) se suma por producto junto con los productos directos que controlan stock, y se consume **una vez por producto en orden ascendente de `productId`** (D33, D76).
- **S6** — Stock insuficiente de cualquier insumo configurado: 422, pedido rechazado completo y nada guardado. Mensaje: «No hay suficiente de <insumo> para <preparación>: se necesitan N <unidad> y hay M.»
- **S7** — Los insumos consumidos se registran en `order_item_lot` (ítem de la preparación → lote del insumo). `OrderService.distribute` se generaliza para recibir la cantidad que cada ítem necesita del insumo. Cancelar (solo `PENDING`, D11) devuelve a los lotes exactos con `ORDER_CANCEL_RETURN`, una sola vez, usando lo consumido y no la receta actual.
- **S8** — Idempotencia y trazabilidad según D76: `Idempotency-Key` sin cambios; cada lote tocado deja un `stock_movement` `SALE` con `product_id` = insumo, `order_id`, usuario y fecha del `Clock`. Sin columnas nuevas en `stock_movement`.
- **S9** — Pruebas (los 9 casos de P6): receta simple; varias unidades; varios ingredientes; reintento con `Idempotency-Key`; stock insuficiente sin pedido parcial; producto sin receta; cancelación (lotes exactos, una sola vez); insumo no vendible usado en receta; saldo final igual al consumo esperado.
- **S10** — No se cargan cantidades del recetario como definitivas; no se crean recetas masivamente; el seed no inserta recetas. No se ejecuta ninguna migración ni se toca producción; V19 se probaría primero en una copia de la base (D75). No push ni despliegue.
- **S11** — Documentación: `docs/02-modelo-datos.md`, `docs/03-api.md`, `docs/01-especificacion-funcional.md`, `docs/04-backlog.md`, `CLAUDE.md` («Fuera de alcance») y la referencia rota a `odd/tasks/insumos-recetas.md` en `docs/10-auditoria-flujo-operativo.md`.

## Tasks

- [ ] **T1** — S1, S2, S3 (backend): V19, `RecipeService`, endpoints, validaciones, pruebas. Ruta: delegated (`developer`; regla del proyecto: el orquestador no escribe código de producción). Commit: —
- [ ] **T2** — S4–S9 (backend): extensión de `OrderService.create`/`distribute`, cancelación, pruebas de los 9 casos. Ruta: delegated (`developer`). Commit: —
- [ ] **T3** — S3 (frontend): editor de receta en el formulario de producto del Menú, con pruebas. Ruta: delegated (`developer`). Commit: —
- [ ] **T4** — S11 (docs) y cierre: documentos, `test-runner`, `hu-reviewer`, verificador independiente (riesgo ítem 4: concurrencia). Ruta: inline (docs) + delegated (verificación). Commit: —

## Log

- **L1** (2026-12-05, usuario): «Apruebo P6 completa para pasar a implementación. Confirmo la interpretación de “receta configurada y validada”: no se requiere un estado adicional de validación. Una receta se considera configurada cuando se guarda en el editor, y su carga se realizará únicamente después de revisar y probar sus cantidades. Los productos sin receta deben continuar vendiéndose sin descuento de ingredientes. Implementa siguiendo estrictamente P6, la nueva fase “Fase de Recetas y Descuento de Insumos” y las decisiones D10, D66, D70, D71, D80 y D82. Mantén el alcance aprobado: V19 aditiva para recipe_line. Recetas planas, sin sub-recetas. Descuento en el flujo actual de consume, sin doble descuento. Orden de bloqueo por productId ascendente. Rechazo completo del pedido ante stock insuficiente. Devolución a los lotes exactos al cancelar, una sola vez. Idempotencia y trazabilidad según D76. Ejecuta los 9 casos de prueba definidos en P6 y solicita la revisión del verificador independiente para el riesgo de concurrencia. No cargues cantidades de recetas del recetario como definitivas; primero deben revisarse y probarse. Al finalizar, presenta un resumen de archivos modificados, migración V19, pruebas ejecutadas y resultados. No despliegues en producción ni realices cambios de producción sin mi autorización explícita.»
- Estimación de líneas de autoría: ~600–800 (backend + pruebas ~450, frontend ~200, docs ~100); entrega en 3–4 commits de unidad de trabajo en la rama. Push y PR quedan para el dueño.
- Riesgo: ítem 4 (concurrencia: orden de bloqueos de lotes en `OrderService.create`). Sin ítem 1: V19 solo agrega una tabla.
