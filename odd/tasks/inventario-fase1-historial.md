# Inventario de productos con historial persistente
Objetivo: planificar la Fase 1 solicitada, usando el prompt funcional y la demo existentes como referencias.
Rama: `feat/lcv-inventario-fase1-historial` · entrega: `ask-on-risk` · pruebas: backend `./mvnw verify`; frontend `npm test` y `npm run build`.
Estado: diagnóstico/estrategia aprobados (D70–D75); base aislada creada y migrada hasta V13; verificación independiente y responsive aún incompletas.

## Specs

### S1 — Objetivo y alcance funcional
Fuente: `docs/Prompt_Agente_Inventario_La_Cava_Fase_1_actualizado.md`, §1.

> **Objetivo:** implementar el módulo de inventario de productos dentro de la aplicación existente de La Cava, con control de existencias y trazabilidad mediante un historial persistente de movimientos.

> ### Fase 1 — implementar ahora
>
> - Catálogo de productos.
> - Administración de categorías.
> - Existencias actuales y stock mínimo.
> - Registro de entradas.
> - Registro de salidas manuales.
> - Ajustes por conteo físico.
> - Historial persistente, consultable y de solo lectura.
> - Descuento de productos vendidos directamente desde el módulo Pedidos, únicamente si el flujo actual permite identificar con certeza el evento de venta confirmada.

> No implementar en esta fase:
>
> - Recetas o composición de platos.
> - Relación de ingredientes con platos del menú.
> - Descuento automático de ingredientes al vender platos.
> - Consumo de ingredientes por preparación o porción.
> - Cálculo de costo por porción, costo de recetas o rentabilidad de platos.

La aceptación funcional se limita a los criterios del documento fuente (§7) que puedan implementarse extendiendo el modelo existente sin un segundo descuento de Pedidos. Los criterios de integración de ventas directas y compensaciones quedan condicionados a demostrar el vínculo e idempotencia del flujo real; no se reescribe Pedidos por inferencia.

### S2 — Demo y persistencia
Fuente: documento funcional, §2.

> La demo HTML sirve para entender pantallas, navegación, formularios, filtros y comportamiento esperado. **No impone la arquitectura técnica**. No reutilices `localStorage` como persistencia de producción: la aplicación debe usar su backend y base de datos actuales.

### S3 — Diagnóstico y aprobación antes del código
Fuente: documento funcional, §§3 y 10.

> **Modo de trabajo obligatorio:** primero diagnosticar y proponer el plan técnico. No modificar código hasta presentar el diagnóstico y recibir aprobación.

> **Detente y espera aprobación** antes de cambios en Pedidos, migraciones compartidas o modificaciones estructurales.

### S4 — Instrucciones del usuario para esta ejecución

> hola revisa este documento: C:\Users\haper\Documents\la-cava-app\docs\Prompt_Agente_Inventario_La_Cava_Fase_1_actualizado.md
>
> vamos a tomar el demo para esta modificacion, crea una nueva rama
>
> este es el demo propuesto para ese cambio: C:\Users\haper\Documents\la-cava-app\docs\la_cava_inventario_fase1_demo_historial_actualizada.html
>
> lleva en orden lo que vas hacer en el documento de backlog y decisiones, estamos aplicando odd, tu eres el agente orquestador y pon otros modelos para realizar la codificacion y pruebas

### S5 — Decisión aprobada de arquitectura

Respuesta del usuario, 2026-11-30:

> Aprobar diagnóstico y extender inventario existente (Recommended)

La decisión D70 conserva `Product`, categorías y lotes/movimientos existentes como una sola fuente de stock; mantiene FEFO y prohíbe un segundo descuento de Pedidos. Cualquier modificación adicional del flujo de Pedidos queda fuera de esta implementación hasta una decisión futura.

### S6 — Precisión de cantidades aprobada
Fuente: documento funcional, §4.1.

> No asumir que todas las unidades son enteras. Revisar si el negocio requiere cantidades decimales (por ejemplo, peso o volumen).

Respuesta del usuario, 2026-11-30:

> Solo unidades enteras (Recommended)

D71 conserva cantidades enteras en inventario y mantiene el contrato de Pedidos sin cambios.

### S7 — Alcance de los productos aprobado
Fuente: documento funcional, §4.1 y §4.6.

El `Product` existente es un producto vendible del Menú y requiere un precio de venta positivo. La ficha de Inventario define costo de compra/proveedor pero no precio de venta. Respuesta del usuario, 2026-11-30:

> Solo productos vendibles del Menú (Recommended)

D72 limita el catálogo a productos con un precio de venta real; no se crean artículos no vendibles ni se inventan precios.

### S8 — Ajustes de conteo físico
Fuente: documento funcional, §4.3.

> En ajustes, el usuario informa la existencia real contada. El sistema calcula la diferencia entre existencia anterior y nueva. Debe conservarse el signo del delta para saber si el ajuste aumentó o disminuyó el stock.

D73: un delta negativo consume lotes FEFO; un delta positivo crea un lote nuevo y exige su fecha de vencimiento real para preservar el modelo actual.

### S9 — Error de arranque reportado; resolución pendiente
Reporte del dueño, 2026-11-30:

> Migration checksum mismatch for migration version 13
> -> Applied to database : -411251530
> -> Resolved locally    : 459673731

El historial local debe permanecer intacto. D74 autoriza usar una base nueva para esta rama, sin reparar ni borrar el historial de la base anterior.

Respuesta del usuario, 2026-11-30:

> Sí, autorizo crear la base de datos local aislada `lacava_inventario_fase1`.
>
> Puedes utilizarla exclusivamente para esta rama y ejecutar las migraciones desde cero.
>
> La base de datos local anterior debe permanecer intacta por ahora, aunque no sea necesario conservar sus datos.
>
> No ejecutes Flyway Repair sobre la base anterior ni modifiques su historial de migraciones.
>
> Quiero mantener aislado el desarrollo de Inventario Fase 1 para evitar conflictos con las otras ramas.

D74 autoriza la base nueva de esta rama y solo esa base. La base previa, sus datos y su historial no se tocarán.

### S10 — Estrategia de integración futura aprobada
Respuesta del usuario, 2026-11-30:

> Quiero aclarar la estrategia de integración a nivel de bases de datos.
>
> La base `lacava_inventario_fase1` será exclusivamente para desarrollo y pruebas.
>
> Cuando finalicemos, la base de datos actual de La Cava seguirá siendo la base definitiva.
>
> Necesito que prepares la integración mediante migraciones Flyway, sin reemplazar la base actual ni sobrescribir sus datos.
>
> Antes de integrar:
>
> 1. Comparar los esquemas de ambas bases.
> 2. Comparar los historiales flyway_schema_history.
> 3. Identificar conflictos de versiones y checksums.
> 4. Revisar las relaciones con las tablas existentes de productos, menú y pedidos.
> 5. Preparar migraciones compatibles con el esquema actual.
> 6. Probarlas sobre una copia de la base actual.
> 7. Verificar que todos los datos existentes se conserven.
>
> Los datos ficticios de desarrollo no deben migrarse a la base definitiva.
>
> No ejecutar repair, borrar tablas ni modificar la base actual sin autorización.
>
> Por ahora, documenta esta estrategia y continúa con el desarrollo aislado.

D75 registra este protocolo futuro; las comparaciones de ambas bases y la integración no se ejecutan durante el desarrollo aislado.

### S11 — Vista principal de Inventario alineada con la demo

La pantalla `/inventario` debe presentar primero el catálogo de productos y las vistas de Categorías e Historial de movimientos de la demo. La antigua página de lotes/vencimientos con sus métricas de agotados/por vencer, filtros de temporada y columnas de vencimientos no es la vista principal solicitada. Mantener el modelo de lotes/FEFO y las operaciones de entrada/salida/ajuste detrás de los flujos pertinentes; no sustituir la aplicación por el HTML ni usar `localStorage`. Los textos actuales que el dueño señaló aparecen en L17.

## Tasks

- T1 — S1–S4 — inline, diagnóstico y branch — `done`; no commit (branch creado; informe de diagnóstico listo).
- T2 — S1–S5 — inline, aprobar diagnóstico y modelo — `done`; D70 aprobado, sin commit.
- T3 — S1–S8 — inline, congelar contrato API/modelo y reglas de ajuste — `done`; D70–D73 aprobadas/registradas; ver L7.
- T4 — S1–S8 — delegated direct, backend/migración/servicios/API y pruebas como unidad — `partial`; 54 pruebas focalizadas y 479 del backend pasan; falta RED previo a implementación y verificación independiente. Riesgo items 1, 3 y 4 (datos, contratos, concurrencia).
- T5 — S1–S8, S11 — delegated direct, frontend/API cliente/pantallas y pruebas responsive como unidad independiente — `partial`; vista principal reemplazada (L19–L20): `npm test` 548 pruebas y `npm run build` pasan (test-runner independiente); hu-reviewer: bloqueante de cobertura corregido (4 pruebas de LotDetail restauradas); falta validación visual 390/768/1920 px. Riesgo item 3 (contrato UI compartido).
- T6 — S1–S5, S7 — integración adicional de Pedidos — `out of scope`; el descuento actual al crear `PENDING` se conserva; no añadir otro ni cambiar cancelación/idempotencia.
- T7 — S1–S8 — verificación focalizada, build/pruebas y revisión independiente si el riesgo final nombra un ítem alto — `partial`; el verificador no pudo crear sus scratch copies, así que no hay probes ni veredicto; viewport pendiente.
- T8 — S9 — inline, crear/verificar la base aislada y arrancar desde el historial de esta rama — `done`; propietario `lacava`, Flyway V13 `success`, health `/api/v1/health` responde `UP`. La base anterior no se modificó ni reparó.
- T9 — S10 — inline, documentar el protocolo de integración futura — `done`; D75 aprobada. No comparar ni modificar la base definitiva durante esta fase.
- T10 — S11 — inline, localizar/instalar skill Playwright CLI y verificar viewport — `blocked`; no se halló skill/CLI local y falta autorización para buscar/descargar desde un destino remoto específico; no ejecutar `npx` ni instalar dependencias.

## Log

### L1 — Solicitud original
hola revisa este documento: C:\Users\haper\Documents\la-cava-app\docs\Prompt_Agente_Inventario_La_Cava_Fase_1_actualizado.md

vamos a tomar el demo para esta modificacion, crea una nueva rama

este es el demo propuesto para ese cambio: C:\Users\haper\Documents\la-cava-app\docs\la_cava_inventario_fase1_demo_historial_actualizada.html

lleva en orden lo que vas hacer en el documento de backlog y decisiones, estamos aplicando odd, tu eres el agente orquestador y pon otros modelos para realizar la codificacion y pruebas

### L2 — Diagnóstico y estado
- La rama nueva es `feat/lcv-inventario-fase1-historial`, creada desde `main` en `604b1fc`; los dos documentos de entrada siguen siendo archivos sin seguimiento y se preservaron.
- El proyecto usa Spring Boot/Java 21, PostgreSQL/JPA/Flyway y Angular 22. Ya existe inventario por lotes FEFO y categorías del menú; no es una app vacía para copiar la demo.
- Evidencia spot-check: `backend/src/main/java/co/lacava/gestion/orders/application/OrderService.java:127–188` crea el pedido `PENDING`, consume inventario con `SALE` en la transacción; `:197–219` cancela solo `PENDING` y devuelve existencias a lotes originales. No añadir un segundo descuento desde Inventario.
- La propuesta para enlazar el nuevo historial con productos/lotes existentes queda como P5 en `docs/05-decisiones.md`; no fue adoptada. El backlog deja LCV-HU-47 bloqueada hasta aprobación.
- Engram no está disponible en este runtime; el espejo `odd/inventario-fase1-historial/tasks` queda pendiente. Este archivo local es la fuente de verdad mientras tanto.
- Próximo paso: esperar respuesta del dueño sobre el diagnóstico y P5. No modificar código, migraciones ni Pedidos antes de esa aprobación.

### L3 — Decisión del dueño
2026-11-30: Aprobar diagnóstico y extender inventario existente (Recommended)

Se aprueba la recomendación: extender el inventario por lotes actual, mantener una sola fuente de existencias y conservar el descuento actual de pedidos sin crear otro. D70 queda adoptada. Próximo paso: cerrar el contrato técnico, luego ejecutar las unidades backend y frontend con escritores separados y superficies disjuntas; validar con pruebas y verificación independiente por el riesgo de migración/contratos. El ajuste adicional a Pedidos permanece fuera de alcance.

### L4 — Contratos y brechas confirmados
- La API actual expone `/products`, `/categories`, `/inventory` y `/inventory/movements`; los movimientos ya están paginados y guardan usuario/origen por pedido, pero no guardan stock anterior/nuevo ni referencia al ítem/reverso (`docs/03-api.md:22–52`; `inventory/api/InventoryController.java:65–74`; `MovementView.java:7–19`).
- El historial completo de lectura no está en UI: hoy solo se muestran 10 movimientos recientes del producto seleccionado (`frontend/src/app/features/inventory/lot-detail.ts:98–115`).
- Las brechas confirmadas incluyen proveedor/presentación/costo y unidad de control en Product, categorías activables, motivo de entrada, ajuste al conteo real con delta con signo, snapshots de existencia y filtros por texto/tipo. Todo debe extender el contrato existente y preservar lotes/FEFO.
- El esquema actual usa enteros para cantidades de lotes, movimientos e ítems de pedido (`V3__create_menu_and_stock.sql:10–61`; `V5__create_orders.sql:30–53`). Por requerimiento del §4.1, la política de decimales queda bloqueada en P5 antes del contrato o migración. No se tocaron archivos de código.

### L5 — Decisión del dueño
2026-11-30: Solo unidades enteras (Recommended)

D71 fija cantidades enteras para la Fase 1. Se mantiene el esquema existente para cantidades; cualquier soporte de fracciones queda para una decisión futura.

### L6 — Brecha de modelo y decisión pendiente
- El `Product` actual exige precio de venta positivo y representa un producto del Menú (`ProductRequests.java:36–46`; `V3__create_menu_and_stock.sql:10–25`); la ficha del prompt solo define costo de compra, proveedor, presentación y stock (`Prompt_Agente_Inventario_La_Cava_Fase_1_actualizado.md:101–112`).
- Los lotes requieren fecha de vencimiento real y no admiten nulo (`ReceiveLotRequest.java:9–15`; `V3__create_menu_and_stock.sql:30–42`). Un ajuste positivo requiere asignar el sobrante a un lote con vencimiento real; no usar una fecha ficticia.
- P6 queda pendiente: confirmar si se inventarían únicamente productos vendibles del Menú. El ajuste positivo debe respetar lotes; la regla de captura de vencimiento se resolverá en el contrato tras el alcance de producto. No se cambió código.

### L7 — Alcance resuelto y contrato congelado
- Decisiones del usuario, 2026-11-30: “Solo unidades enteras (Recommended)” y “Solo productos vendibles del Menú (Recommended)”. D71 y D72 adoptadas; D73 registra la adaptación técnica de ajustes por lotes.
- Producto: añadir `controlUnit`, `purchasePresentation`, `purchaseCost` y `supplier` al contrato de Product; conservar `price`, `active`, categorías, stock mínimo y comportamiento de venta. `POST/PUT` de producto nunca recibe stock editable; el stock inicial sigue siendo un lote transaccional.
- Categoría: extender `description` y `active`; `GET /categories` conserva el comportamiento predeterminado y admite `active=true` para selectores de producto. No permitir nuevas asignaciones a categoría inactiva; conservar productos/historial ya asociados.
- Inventario: conservar `GET /inventory` y sus filtros actuales, con opción `includeInactive=true` para que el Administrador pueda reactivar productos desde Inventario. Entrada sigue creando lote con vencimiento real y motivo obligatorio; salida manual conserva consumo FEFO y registra motivo.
- Ajuste: agregar `POST /inventory/adjustments` con `productId`, `countedStock`, `reason` y `expiresOn` requerido solo cuando el delta sea positivo; capturar el delta con signo, consumo FEFO si es negativo y lote nuevo si es positivo.
- Historial: extender `GET /inventory/movements` con filtros `q` (producto/motivo/usuario), `type`, `from`, `to` y paginación backend; filas exponen los campos actuales más `previousStock`, `newStock` y `origin`. No crear operaciones ordinarias de editar/borrar movimientos ni cambiar Orders.
- Compatibilidad: migración aditiva V13; mantener todos los campos/contratos actuales y los datos históricos. Para eventos anteriores sin origen explícito, exponer origen `LEGACY` en lugar de inventar si fue entrada, apertura o movimiento manual. El plan no promete las referencias por ítem/reverso que requieren cambios fuera de D70.

### L8 — Resultado parcial de escritores y verificación
- Frontend T5: `npm test` pasó (49 archivos, 551 pruebas) y `npm run build` pasó. Se observaron dos RED iniciales (primero 6 fallos, luego 1), pero no RED para todos los casos detallados; no hubo verificación visual en 390/768/escritorio/1920 px. El writer dejó implementado el cambio, no completo.
- Backend T4: el primer `./mvnw.cmd verify` salió con 472 pruebas, 0 fallos y 380 errores antes de aserciones: `Schema validation: missing column [min_stock] in table [product]`. El writer identificó 14 migraciones compiladas frente a 13 fuentes en `backend/target` y no limpió ni volvió a verificar; T4 permanece parcial, sin RED/GREEN.
- El `gentle-ai review assess` de la diff no pudo evaluar el candidato porque existen untracked files que requieren inventario explícito; no se toma como PASS. Reintentar el assessment solo sobre el candidato final y normalizado.
- Próximo paso: usar `clean` sobre `backend/target` (artefacto ignorado/generado ya comprobado), volver a ejecutar `verify` contra la BD de pruebas configurada y resolver fallos; después completar verificación visual, evaluación de riesgo y verificador independiente para los riesgos 1/3/4.

### L9 — Verificación posterior a la corrección
- La única migración V13 en fuente es `V13__inventory_product_history.sql`; el duplicado `V13__ingredients_and_recipes.sql` y `V14__import_and_kardex.sql` estaban solo en `backend/target/classes`. `backend/target` está ignorado por Git; Maven clean removió esos artefactos, no cambió fuente ni el esquema de migraciones.
- Backend con Maven 3.10.1 local: suite focalizada (54 tests) y `verify` (479 tests) pasan, 0 fallos/errores. La consulta de compatibilidad confirmó 13 migraciones fuente y 13 compiladas. Un error inicial del fixture de history/migration se corrigió y la suite final pasó.
- Frontend: writer `npm test` (49 archivos/551 tests) y `npm run build` pasan; padre repitió `npm test` y observó los mismos 49/551 aprobados.
- `git diff --check` pasa; Git muestra advertencias de LF→CRLF al tocar archivos. No hubo cambios dentro de los dos documentos originales del usuario.
- Límite de evidencia: no se observó RED backend antes de su implementación; los fallos de backend fueron vistos después del primer código. En frontend se vieron dos RED parciales, no uno por cada regla. La verificación visual a 390/768/escritorio/1920 px y la revisión independiente todavía están pendientes.
- Próximo paso: verificador independiente sobre el feature completo; luego aplicar sus probes como regresión si corresponde, cerrar la verificación visual y hacer las revisiones nativas/delivery gates aplicables.

### L10 — Linaje de migración en la base local
- El usuario reportó `Migration checksum mismatch for migration version 13`, checksum aplicado `-411251530` y local `459673731`.
- La fuente de esta rama contiene solo `V13__inventory_product_history.sql`; `main` (`604b1fc`) llega a V12. La rama preexistente `feat/lcv-insumos-recetas` contiene `V13__ingredients_and_recipes.sql` y `V14__import_and_kardex.sql`, además de cambios a recetas/insumos y Orders.
- Diagnóstico: el checksum de la base proviene de esa otra línea de migración. El error anterior de “dos V13” sí era un artefacto de `backend/target`; `clean verify` lo eliminó. No se ejecutó `repair` ni se tocó la base existente.
- P7 bloquea solo el arranque contra esa base: recomendación a decidir, crear/usar una base local separada para esta rama y preservar la existente. No fusionar la rama de recetas ni cambiar el alcance aprobado D70.
- El verificador independiente devolvió resultado incompleto por fallos al crear scratch en Windows; no ejecutó probes y no emitió veredicto. No se reintentará el mismo setup; esta unidad queda parcial.

### L11 — Autorización de base aislada
2026-11-30: el dueño autorizó crear `lacava_inventario_fase1`, usarla exclusivamente en esta rama y ejecutar migraciones desde cero. Instruyó preservar intactas la base anterior y su historial y no ejecutar `Flyway Repair`. D74 adoptada. Próximo paso: comprobar que la base nueva no exista ya; crearla solo si está ausente, configurar el perfil local de esta rama y verificar su migración de cero sin conectarse a la base anterior.

### L12 — Estrategia de integración futura
2026-11-30: el dueño confirmó que `lacava_inventario_fase1` solo es para desarrollo/pruebas y que la base actual seguirá siendo la definitiva. Antes de integrar se compararán esquemas e historiales, se resolverán versiones/checksums, se revisarán relaciones de productos/menú/pedidos, se prepararán migraciones compatibles y se probarán en copia con verificación de conservación de datos. Se excluyen seeds ficticios. Sin `repair`, borrado de tablas ni cambios a la base definitiva sin autorización. D75 adoptada; por ahora, seguir aislado.

### L13 — Bloqueo al crear la base aislada
- `application.yml` requiere `DB_USER`/`DB_PASSWORD`; esos valores no están disponibles en el proceso del agente. El archivo local `backend/.env` sí contiene credenciales de DB y se usó solo para una consulta local de catálogo, sin mostrar valores.
- La consulta read-only a localhost confirmó que `lacava_inventario_fase1` no existe y el rol configurado no tiene `CREATEDB`. `psql` sin credenciales tampoco permite consultar el catálogo. No se ejecutó `CREATE DATABASE`, no se modificó ninguna base y no se tocó `flyway_schema_history`.
- Próximo paso: el dueño debe crear esa base con su administrador local o habilitar una conexión local con privilegio `CREATEDB`; no enviar contraseñas por chat. Después se verifica el nombre y se ejecutan migraciones desde cero, manteniendo intacta la base anterior.

### L14 — Creación local a cargo del dueño
Respuesta del usuario, 2026-11-30:

> La crearé con mi admin local (Recommended)

`application-local.yml` ya apunta a `lacava_inventario_fase1`. La base aún no existe; no se ejecutó ninguna creación. Cuando el dueño la cree, ejecutar la rama con `mvn spring-boot:run -Dspring-boot.run.profiles=local` para aplicar migraciones desde cero. No compartir credenciales por chat.

### L15 — Reintento de arranque antes de crear la base
El dueño ejecutó el perfil `local`; el log confirma `FATAL: no existe la base de datos lacava_inventario_fase1` (SQLState `3D000`). El perfil local apunta al nombre aislado correcto; Flyway no llegó a conectarse y no aplicó migraciones. La base anterior continúa intacta. Esperar que el dueño cree la base con su administrador local antes de reintentar.

### L16 — Base aislada y backend verificados
- El dueño creó `lacava_inventario_fase1` con propietario `lacava`. Consulta de solo lectura confirmó que `flyway_schema_history` existe y su última migración es `13 | inventory product history | success=true`.
- `GET http://localhost:8081/api/v1/health` devolvió `{"status":"UP","db":"UP"}` usando el perfil `local`.
- No se ejecutó `Flyway Repair` ni se modificó la base anterior. El arranque anterior falló porque la base aún no existía; tras crearla, las migraciones iniciaron desde cero.

### L17 — Corrección solicitada por el dueño
2026-11-30, solicitud verbatim:

```text
usa la extension de Playwright cli el skill instalalo por que lo que veo en invetarios no es lo que se propuso sigue estando:
La Cava · Copas y tablas
Inventario
Existencias por producto, lotes, temporadas y fechas de vencimiento

Exportar movimientos (CSV)
Tipos de salida
Historial de movimientos
Dar de baja vencidos
− Registrar salida
± Ajustar existencia
＋ Registrar entrada

Agotados (no se ofrecen)
0

Stock bajo
0

Por vencer (≤ 3 días)
0

Unidades vencidas
0
Sin vencidos
Buscar producto
Buscar producto…
Categoría
Todas las categorías
Estado
Todos los estados
Temporada
Todas las temporadas
Producto	Temporada	Vigente	Mínimo	Próximo vencimiento	Vencidas	Estado

🥤
Alternativa sin alcohol + Un bocado a tu elección
Combos
—	27	5	30/11/2027
en 365 días
0	
Disponible

🍹
Bebida de temporada
Combos
—	28	5	30/11/2027
en 365 días
0	
Disponible

🍺
Cerveza + Tapa española
Combos
—	27	5	30/11/2027
en 365 días
0	
Disponible

🍷
Copa de vino + Tabla mini de quesos y frutos secos
Combos
—	27	5	30/11/2027
en 365 días
0	
Disponible

🥃
Cuba libre + Patacones con guacamole y pico de gallo
Combos
—	26	5	30/11/2027
en 365 días
0	
Disponible

🍍
Guaro tropical + Arepitas con chorizo en melao
Combos
```

The current frontend still renders the lot/season/expiry page as the default inventory view. Reopen T5 to replace the primary screen with the demo's product, category, and movement views while retaining the approved FEFO-backed operations.

### L18 — Playwright local discovery
- `.atl/skill-registry.md`, los directorios locales de skills, `PATH` y `frontend/node_modules` no contienen un skill/binario Playwright CLI.
- No se hizo búsqueda/instalación remota. T10 requiere autorización de destino y acceso antes de instalar; mientras tanto, la corrección visual continúa con el runner Angular existente.

### L19 — Decisiones del dueño sobre T5 (2026-11-30)
1. Las tarjetas "Por vencer" y "Vencidos" no deben navegar a Movimientos; sin enlace o retiradas si no aportan información real.
2. No implementar control de vencimientos ni lotes en esta fase; se evaluará después como ampliación funcional.
3. Mantener pestañas Productos, Categorías y Movimientos como navegación principal.
4. Revisar los 31 tests RED sin eliminar pruebas solo para que pasen.
5. Re-ejecutar `npm test` y `npm run build`; ejecutar hu-reviewer y test-runner.
6. Validación visual a 390, 768 y 1920 px; si no hay Playwright, otro mecanismo o documentar la limitación.
7. Revisar código sin uso (`inventory-stats.*`, `InventoryService.list()`, constantes de `inventory.model.ts`) sin eliminar sin verificar dependencias.
8. No comenzar otra fase hasta presentar resultados.

### L20 — Resultado de la ronda de revisión de T5
- Vista `/inventario`: pestañas Productos (defecto, reutiliza `MenuPage` en `inventoryMode`), Categorías (`CategoryDialog` en `pageMode`) y Movimientos (`movement-history`); acciones secundarias (entrada/salida/ajuste, baja de vencidos, tipos de salida, CSV, ver lotes); nuevo `product-movement-dialog.*`.
- Tablero: tarjetas "Por vencer" y "Con lotes vencidos" pasan a `<div>` informativas (dato real del backend); "Agotados" sigue enlazando a `?state=OUT`; `?state=EXPIRING|HAS_EXPIRED` se ignoran.
- **Revertido en el cierre (L21):** este cambio del Dashboard NO entra en T5; ver L21.
- Código muerto eliminado tras grep: `inventory-stats.{ts,html,scss}` (deleciones staged por `git rm --cached`), `InventoryService.list()`, `InventoryQuery`, `InventoryStateFilter`, `STATE_PILLS`, `INVENTORY_STATE_FILTERS`, `expiryLabel`. Conservados: `INVENTORY_URL`, `InventorySummary`/`summary()`, `InventoryRow`, `InventoryState`, `LOT_STATUS_PILLS`.
- RED: 31/31 fallos observados contra la vista vieja, el primero por una solicitud HTTP abierta que contaminó el resto; no se pudo reconstruir el detalle por prueba. Las pruebas eliminadas (filtro de temporada, paginación de lotes, pills de vencimiento, "Ver todos") probaban la tabla vieja. hu-reviewer detectó la pérdida de 4 pruebas de `LotDetail` (HU-25 CA1, CA4 detalle, CA4/reload x2); restauradas.
- Verificación: `npm test` 49 archivos / 548 pruebas OK; `npm run build` OK con aviso de presupuesto `menu-page.scss` 5.76 kB (límite 4 kB; no se comprobó si ya existía en HEAD). El 551 del contexto previo no se pudo reconciliar con 549/544/548.
- Validación visual: NO realizada. Sin Playwright; la app exige login ADMIN; la extensión Claude in Chrome no estuvo disponible en la sesión. Revisión estática del SCSS: tabla de movimientos con `min-width: 1050px` (scroll horizontal a 768 px), 1 columna a 390 px; sin verificar renderizado.
- No críticos del reviewer: barra de acciones secundarias visible también en Categorías y Movimientos.
- Pendiente: validación visual 390/768/1920 px (T10) y decisión del dueño sobre el commit.

### L21 — Cierre de T5 y decisiones del dueño (2026-11-30)
1. T5 aprobada tras la validación funcional, técnica y visual (ver `docs/10-validacion-t5-inventario-fase1.md`). Backend 489 y frontend 575 pruebas pasan; build compila.
2. Vencimiento: se mantiene obligatorio (D71, D73); la demo es referencia de presentación y prevalece la documentación aprobada.
3. Dashboard: el dueño ordenó NO modificar otros módulos en el cierre de T5. Las tarjetas "Por vencer" y "Con lotes vencidos" siguen siendo enlaces a `/inventario` con su prueba de navegación (cambio de L19/L20 revertido). Si se quiere retirar ese enlace, es una tarea independiente. Consecuencia conocida: los enlaces `?state=EXPIRING|HAS_EXPIRED` aterrizan en Productos y el parámetro se ignora.
4. Entrega en cuatro commits: historial/ajustes (backend), metadatos de producto y categoría (backend), vista de Inventario (frontend) y documentación. Fuera del commit: `application-local.yml`, `docs/09`, `docs/Prompt_Agente…` y `odd/tasks/insumos-recetas.md`.
