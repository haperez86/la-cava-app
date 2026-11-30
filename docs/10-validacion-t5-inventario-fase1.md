# Validación funcional T5 · Inventario Fase 1 (demo vs. implementación)

Fecha: 2026-11-30 · Entorno: frontend `localhost:4201`, backend `localhost:8081`, base `lacava_inventario_fase1` (PostgreSQL) · Navegador: Chrome (extensión).
Demo de referencia: `docs/la_cava_inventario_fase1_demo_historial_actualizada.html`.
Estado de código: sin cambios en esta validación (solo se ejecutó la app). Sin commit.

Leyenda: **COMPLETADO** (funciona de punta a punta, observado) · **PARCIAL** (existe pero difiere o falla en algo) · **PENDIENTE** (no existe). "BD" = confirmado contra backend/PostgreSQL (el dato sobrevivió a recargar).

## 1. Escenario solicitado (ejecutado en la UI real)

| Paso | Resultado observado | Estado |
|---|---|---|
| Crear producto «Prueba T5 Validacion» con 20 u. | Existencia 20; movimiento `INITIAL_STOCK` +20 (0→20) | OK · BD |
| Entrada de 10 | 20→30, «Lote registrado: 10 ×…» | OK · BD |
| Salida de 3 (Consumo interno) | 30→27, «Salida registrada» | OK · BD |
| Ajuste a 25 | 27→25, movimiento −2 | OK · BD |
| Historial | 4 movimientos con anterior/nueva correctas (20, 30, 27, 25) | OK |
| Recargar (F5) | Existencia 25 y los 4 movimientos persisten | OK · BD |
| Salida de 26 con 25 disponibles | Bloqueada: «Solo hay 25 disponibles.» (mismo texto que el backend, `OutputIntegrationTest:283`); existencia intacta | OK |

## 2. Matriz comparativa

### Productos
| Funcionalidad de la demo | Implementación | Estado |
|---|---|---|
| 4 tarjetas (registrados / disponibles / stock bajo / agotados) | Presentes; «Stock bajo» pasó de 0 a 1 al subir el mínimo de la prueba (BD) | COMPLETADO |
| Buscador | Busca por nombre; **no** por proveedor (la demo sí) | PARCIAL |
| Filtro por categoría y por estado | Estado verificado (Disponible 9, Stock bajo 1); categoría presente (solo existe «Combos») | COMPLETADO |
| Tabla con 9 columnas de la demo | Presentes; añade «Venta: $» bajo el nombre y acciones extra «Ver lotes» y «Retirar de la carta» | COMPLETADO |
| Presentación de compra bajo el nombre (o «Sin presentación definida») | No se muestra en el listado (aparece el precio de venta) | PARCIAL |
| Nuevo producto (nombre, categoría, unidad, mínimo, costo, presentación, proveedor) | Todos presentes y guardan en BD; añade precio, descripción, temporada | COMPLETADO |
| «Existencia inicial» | Se reemplazó por «Lote inicial» (cantidad **y fecha de vencimiento obligatoria**), escondido en un desplegable «▸ Lote inicial». Crea el movimiento inicial | PARCIAL (desvío FEFO; poco descubrible) |
| Editar producto (existencia bloqueada) | Edita mínimo/proveedor y persiste; la existencia no se edita | COMPLETADO · BD |
| Pie «Mostrando n de m» y aviso del alcance del inventario | Pie presente; el aviso no se verificó | PARCIAL |

### Categorías
| Funcionalidad | Implementación | Estado |
|---|---|---|
| Tarjetas (activas / clasificadas) | Presentes (1 y 9) | COMPLETADO |
| Listado con productos asociados y estado | Presente | COMPLETADO |
| Crear (con descripción) | OK · BD (formulario en línea, no modal) | COMPLETADO |
| Editar | OK · BD | COMPLETADO |
| Activar / desactivar | OK · BD | COMPLETADO |
| Eliminar sin productos (con confirmación propia) | OK · BD | COMPLETADO |
| Bloqueo de eliminar con productos asociados | **No ejecutado** (no quise tocar «Combos»); el botón no se deshabilita | PARCIAL (sin verificar) |
| Renombrar propaga a productos; inactiva no se ofrece al crear producto | No verificado | PARCIAL (sin verificar) |

### Registro de movimientos
| Funcionalidad | Implementación | Estado |
|---|---|---|
| Un único «Registrar movimiento» con selector de tipo | Tres accesos (Registrar entrada / salida / Ajustar existencia) siempre visibles y selector por fila («Movimiento»). La vista Movimientos no tiene el botón propio | PARCIAL |
| Entrada | Funciona; exige fecha de vencimiento y motivo | COMPLETADO · BD (desvío FEFO) |
| Salida manual | Funciona; exige tipo (Consumo interno, Merma, Producto dañado, Ajuste) y observación; muestra «Disponible: n» | COMPLETADO · BD |
| Ajuste a existencia total | «Existencia real contada» + motivo; muestra anterior | COMPLETADO · BD |
| Salida > existencia bloqueada | Sí | COMPLETADO |
| Venta directa (simulada) | No existe como formulario; las ventas llegan desde Pedidos y aparecen en el historial (`Pedido #7`, origen ORDERS) | PENDIENTE (por diseño) |

### Historial
| Funcionalidad | Implementación | Estado |
|---|---|---|
| Tabla (fecha, producto, tipo, cantidad, anterior, nueva, motivo, usuario) | Presente + columna «Origen» | COMPLETADO · BD |
| Solo lectura | Sin editar ni eliminar | COMPLETADO |
| 4 tarjetas resumen (entradas / salidas / ajustes / total) | **No existen** | PENDIENTE |
| Buscar por producto, motivo, usuario | OK | COMPLETADO |
| Filtro por fechas | OK (futuro → 0; hoy → 4) | COMPLETADO |
| Filtro por tipo | **Defectuoso**: «Ajuste» devuelve 0 para un conteo nuevo (se guarda como `ADJUSTMENT_OUT`, que el filtro etiqueta «Ajuste anterior»); «Consumo interno» devuelve 0 aunque existe un movimiento de ese tipo (solo «Salida manual» lo encuentra) | PARCIAL |
| Columna «Origen» | Muestra valores técnicos crudos: `INVENTORY`, `INITIAL_STOCK`, `ORDERS` | PARCIAL |
| Motivo del stock inicial | Aparece «—» (la demo: «Existencia inicial al crear el producto») | PARCIAL |
| Paginación | Extra, funciona («1–10 de 26») | COMPLETADO |

## 3. Responsive (medido sobre `/inventario`, iframe al ancho exacto)

| Ancho | Productos | Movimientos | Modal de entrada | Desbordamiento de página |
|---|---|---|---|---|
| 390 px | Tarjetas por producto | Tarjetas por movimiento | Cabe (375 px) | No |
| 768 px | Menú lateral, tarjetas 2×2, buscador a fila completa | Tabla de 1050 px con scroll interno | Cabe | No |
| 1920 px | Tabla completa | Tabla completa sin scroll | Cabe | No |

## 4. Pruebas automáticas
Última corrida de esta sesión: `npm test` 548 pruebas pasan y `npm run build` pasa (aviso de presupuesto de `menu-page.scss`). No se eliminó ninguna prueba. Backend no se volvió a ejecutar en esta validación.

## 5. Evidencias (capturas)
Carpeta `C:\Users\haper\AppData\Local\Temp\claude-chrome-screenshots-KiT1jA\`:
- `screenshot-1796076264768-0.jpg` Productos (escritorio)
- `screenshot-1796076272941-1.jpg` Nuevo producto
- `screenshot-1796076287753-2.jpg` Validación del formulario (categoría / vencimiento)
- `screenshot-1796076303998-3.jpg` Selector «Registrar movimiento»
- `screenshot-1796076356219-4.jpg` Salida bloqueada («Solo hay 25 disponibles.»)
- `screenshot-1796076378867-5.jpg` Historial filtrado (4 movimientos)
- `screenshot-1796076446394-6.jpg` Categorías
- `screenshot-1796076552286-7.jpg` Historial a 390 px

## 6. Datos de prueba que quedaron en la base local
Producto «Prueba T5 Validacion» (9 en total ahora) con 4 movimientos (el historial no se puede borrar por diseño). La categoría de prueba se creó y se eliminó.

---

# Ronda de cierre (2026-11-30): correcciones y alineación con la demo

Sin commit. Sin migraciones nuevas ni Flyway repair. Sin cambios en Pedidos, Caja ni en el modo carta de Menú. El listado de productos de Inventario reutiliza `menu-page` (modo inventario) y el formulario de producto se comparte con Menú: solo se cambió orden visual y estilos, sin tocar ids, validaciones ni comportamiento.

## 7. Estado de cada pendiente

| Pendiente | Resultado | Estado |
|---|---|---|
| Tarjetas del historial (entradas, salidas, ajustes, total) | `GET /inventory/movements/summary`, calculado en BD con los mismos filtros del listado. Medido: sin filtro 10/15/1/26; búsqueda «Prueba T5» 2/1/1/4; tipo Entrada 2/0/0/2; Consumo interno 0/1/0/1; Ajuste 0/0/1/1 | COMPLETADO · BD |
| Filtro por tipo | `type=ADJUSTMENT` (IN + OUT) y `outputTypeId`. Opciones: Todos · Entrada · Ajuste · Salida manual (todas) · tipos de salida · Venta directa · Devolución · Baja por vencimiento. Se quitó «Ajuste anterior» y el tipo de salida legado «Ajuste» que duplicaba la opción | COMPLETADO |
| Homologación de tipos backend y etiquetas | Ver tabla 8 | COMPLETADO |
| Columna Origen sin códigos técnicos | «Existencia inicial», «Inventario manual», «Pedido / venta» y «Pedido #id»; el código crudo queda solo en `title` (auditoría). Va como subtexto bajo el producto, como en la demo | COMPLETADO |
| Motivo del stock inicial | «Existencia inicial al crear el producto» (solo UI) | COMPLETADO |
| Buscar productos por nombre y proveedor | Backend `ProductService.search`: OR entre nombre y proveedor. Medido: «proveedor edit», «PROVEEDOR» y «prueba t5» encuentran el producto; «zzzz» no | COMPLETADO · BD |
| Presentación de compra en el listado | Bajo el nombre («Sin presentación definida» si no hay); costo, lugar de compra y demás columnas se mantienen. Modelo `Product` sin cambios | COMPLETADO |
| Categorías: renombrado y propagación | Prueba `t5RenamedCategoryShowsInProducts` | COMPLETADO (backend) |
| Categorías inactivas | `categoryDescriptionActiveAndAssignmentRules` (no se asigna) y `t5InactiveCategoryKeepsExistingProducts` (productos ya asociados siguen visibles y editables; moverlos a una activa funciona; volver a la inactiva da 422) | COMPLETADO (backend) |
| Eliminar categoría con productos | `ca2CannotDeleteCategoryWithProducts` (409) y `ca2CanDeleteOnceProductsMoved` (204). No se ejecutó en el navegador sobre «Combos» para no arriesgar datos | COMPLETADO (backend), sin prueba manual |
| Alineación visual con la demo | Ver sección 9 | COMPLETADO con diferencias |
| Detalle de movimiento | Modal «Detalle del movimiento» (clic, Enter o Espacio; Esc cierra y devuelve el foco) | COMPLETADO |

## 8. Homologación de tipos (backend a etiqueta UI)

| Enum | Quién lo escribe hoy | Etiqueta en fila | Filtro |
|---|---|---|---|
| `LOT_IN` | entrada, existencia inicial (origen `INITIAL_STOCK`), lote de ejemplo | Entrada | Entrada |
| `ADJUSTMENT_IN` / `ADJUSTMENT_OUT` | conteo físico (`adjustCount`); `ADJUSTMENT_OUT` también legado V9 | Ajuste | Ajuste (`ADJUSTMENT`) |
| `MANUAL_OUT` | salida manual con tipo configurable | nombre del tipo (Consumo interno, Merma…) | Salida manual (todas) o el tipo (`outputTypeId`) |
| `WASTE_OUT`, `DAMAGED_OUT`, `INTERNAL_USE_OUT` | nadie (legado V9, enlazado a tipos de salida) | nombre del tipo | por `outputTypeId` |
| `SALE` | pedidos | Venta | Venta directa |
| `ORDER_CANCEL_RETURN` | cancelación de pedido | Devolución por cancelación | idem |
| `EXPIRED_WRITE_OFF` | baja por vencimiento | Baja por vencimiento | idem |

Clasificación de las tarjetas: entradas = `LOT_IN` + `ORDER_CANCEL_RETURN`; salidas = `SALE`, `MANUAL_OUT`, `WASTE_OUT`, `DAMAGED_OUT`, `INTERNAL_USE_OUT`, `EXPIRED_WRITE_OFF`; ajustes = `ADJUSTMENT_IN/OUT`. Documentado en `docs/03-api.md`.

## 9. Alineación con la demo (Productos y Movimientos)

Hecho: un solo encabezado por pestaña con botón principal («Nuevo producto», «Registrar movimiento», «Nueva categoría»); tarjetas con icono arriba a la derecha y las etiquetas de la demo; panel «Historial de movimientos» con pill «Solo lectura · Trazabilidad», filtros en una fila, pie «Mostrando n de m» y aviso «Importante»; tipo como píldora de color (entrada verde, salida roja, venta violeta, ajuste ámbar) y cantidades con signo y color; origen como subtexto; formulario de producto con el orden de la demo; formularios de movimiento con «Existencia actual» destacada. Los atajos sueltos de entrada, salida y ajuste ahora se alcanzan por «Registrar movimiento» o por «Movimiento» en cada fila; «Dar de baja vencidos», «Tipos de salida» y «Exportar CSV» se conservan como acciones secundarias.

Ajuste posterior a la medición en navegador (a 1272 px las palabras se partían y Acciones quedaba cortada): tablas de Productos y Movimientos con celdas sin partir, Acciones pegajosa y menor ancho mínimo. Medido en Chrome a 1272 px: ambas tablas caben en 939 px sin scroll interno.

## 10. Responsive medido (Chrome, ancho exacto vía iframe)

| Ancho | Productos | Movimientos | Modal | Página |
|---|---|---|---|---|
| 390 px | Tarjetas apiladas, encabezado y acciones en columna, tarjetas 2x2 | Tarjetas por movimiento | Cabe (375 px) | Sin desbordamiento |
| 768 px | Sidebar, tarjetas 2x2, tabla sin scroll | Tabla con scroll interno (esperado) | Cabe (620 px) | Sin desbordamiento |
| 1272 px | Tabla sin scroll | Tabla sin scroll, fecha en una línea | n/a | Sin desbordamiento |
| 1920 px | Tabla completa, 4 tarjetas | Tabla completa, 4 tarjetas | Cabe | Sin desbordamiento |

Capturas (carpeta `C:\Users\haper\AppData\Local\Temp\claude-chrome-screenshots-KiT1jA\`, prefijo `screenshot-17960`): demo Productos `77577426-9.jpg`, demo Movimientos `77579241-10.jpg`; implementación 1272 px Productos `78603059-13.jpg` y `78887611-17.jpg`, Movimientos `78617826-15.jpg` y `78896898-18.jpg`; 390 px `78962746-19.jpg` y `78965832-20.jpg`; 768 px `78980436-21.jpg`; 1920 px Productos `80108425-23.jpg` y Movimientos `80112615-24.jpg`.

## 11. Pruebas ejecutadas

| Comando | Resultado |
|---|---|
| `mvn.cmd verify` (backend, `lacava_test`) | 489 pruebas, 0 fallos, 0 errores, BUILD SUCCESS |
| `npm test -- --watch=false` (frontend) | 49 archivos, 571 pruebas pasan |
| `npm run build` | Compila; avisos de presupuesto SCSS: `menu-page.scss` 7.7 kB y `movement-history.scss` 5.7 kB (límite de error 8 kB; margen escaso) |
| Navegador contra backend y PostgreSQL reales | Tarjetas, filtros por tipo y fechas, búsqueda por proveedor y detalle de movimiento verificados; persistencia verificada antes (sección 1) |

No se eliminó ninguna prueba. Ajustes a pruebas existentes (solo selectores, orden o textos por la nueva estructura): tarjetas de producto («Existencias disponibles»), unidad en existencia y stock mínimo, retorno al volver del historial, atajos de entrada/salida/ajuste (ahora vía el selector de movimiento) y el orden de las opciones del filtro. Pruebas nuevas: backend 5 de movimientos, 2 de categorías y 1 de proveedor; frontend 6 `T5`, 18 `T5-vis` y 1 `T5-fix`. RED observado solo en el cambio de proveedor; el resto se escribió junto con el código.

## 12. Vencimientos (análisis; sin cambios y sin cambiar la política FEFO)

- Hoy: entrada, existencia inicial y ajuste al alza crean un lote con `expires_on` NOT NULL y no vencido. No existe stock sin lote ni sin fecha.
- Documentación aprobada: `docs/01` (cada entrada crea lote con vencimiento obligatorio y mayor o igual a hoy), `docs/02` (`expires_on` NOT NULL), `docs/04` (HU de producto CA3) y D73 (ajuste al alza exige fecha real); D71 solo enteros.
- La demo trae «Existencia inicial» sin fecha y con decimales. Contradice D71 y el vencimiento obligatorio; la implementación sigue la documentación aprobada, no la demo.
- **Decisión que requiere su aprobación:** confirmar que se mantiene la fecha obligatoria. Si prefiere el flujo de la demo, habría que registrar una propuesta en `docs/05` y revisar FEFO, lotes y el ajuste al alza; no se hizo nada de eso.

## 13. Pendientes y diferencias restantes

1. **Rango de fechas inválido** (desde mayor que hasta): el backend responde 400 y la UI muestra un toast genérico «Revisa los datos enviados.» con las tarjetas en «—». Falta un mensaje en línea.
2. **Lote inicial** sigue plegado por defecto en el formulario de producto (la prueba HU-23 CA2 lo exige) y pide vencimiento: poco descubrible. Cambiarlo exige cambiar esa prueba; pendiente de su decisión.
3. **Detalle de movimiento** muestra solo «Lote #id»: `MovementView` no trae vencimiento ni datos del lote; añadirlos es un cambio de API.
4. **Accesibilidad:** la fila del historial usa `role="button"` sobre un `<tr>`; alternativa más limpia: un `<button>` real en la celda del producto.
5. **Sin venta directa simulada** (por diseño; las ventas llegan de Pedidos).
6. **Presupuestos SCSS** de `menu-page.scss` y `movement-history.scss` en aviso (margen de 0.2 kB al límite de error).
7. **Pie del historial** conserva «Historial de solo lectura · COP» heredado de la demo; el pie de paginación genérico convive con «Mostrando n de m».
8. **Eliminar una categoría con productos** no se probó en el navegador (sí en backend).
9. Los datos de prueba (producto «Prueba T5 Validacion» y sus movimientos) siguen en la base local `lacava_inventario_fase1`; el historial no se puede borrar por diseño.

---

# Cierre final (2026-11-30)

Sin commit. Decisión del dueño: **la fecha de vencimiento sigue obligatoria** (D71 y D73 prevalecen sobre la demo); no se cambió nada de lotes ni FEFO. Con esto queda cerrado el pendiente 12 y la decisión que se pedía.

**Nota sobre el Dashboard (decisión del dueño):** las tarjetas «Por vencer» y «Con lotes vencidos» del Dashboard NO se modificaron en T5 y siguen enlazando a `/inventario` (con su prueba de navegación). Los parámetros `?state=EXPIRING|HAS_EXPIRED` llegan a la vista Productos, que no filtra por vencimiento; retirar el enlace o filtrar es una tarea independiente. Con este estado final el frontend sigue en 575 pruebas verdes.

## 14. Resultado respecto a la sección 13

| Pendiente de la sección 13 | Estado final |
|---|---|
| 1. Rango de fechas inválido | CORREGIDO: mensaje en línea «La fecha inicial no puede ser posterior a la fecha final.», campos con `aria-invalid`, sin llamadas al backend ni toast genérico; verificado en el navegador |
| 2. Lote inicial plegado por defecto | Se mantiene (la prueba HU-23 CA2 lo exige); la fecha de vencimiento sigue obligatoria por decisión del dueño |
| 3. Detalle sin vencimiento del lote | Pendiente (requiere ampliar `MovementView`/API) |
| 4. `role="button"` sobre `<tr>` | Pendiente (mejora de accesibilidad, no bloquea) |
| 5. Sin venta directa simulada | Por diseño |
| 6. Presupuestos SCSS | Pendiente: `menu-page.scss` 7.7 kB y `movement-history.scss` 5.8 kB, bajo el error de 8 kB |
| 7. Pie con «COP» heredado de la demo | Pendiente (cosmético) |
| 8. Eliminar categoría con productos en navegador | Cubierto por pruebas de backend (409); sin prueba manual |

## 15. Defecto nuevo hallado y corregido en la verificación final

Un ajuste de conteo al alza se guarda como `ADJUSTMENT_IN`, tipo que el frontend no conocía: la píldora salía vacía y en rojo. Corregido: etiqueta «Ajuste», píldora ámbar y cantidad ámbar, en la tabla y en el detalle; `movementTone` quedó como `switch` exhaustivo para que un tipo nuevo del enum no compile sin etiqueta. Prueba de verdad con los 11 tipos.

## 16. Escenario final por el flujo nuevo (Movimientos, «Registrar movimiento», sin producto preseleccionado)

Producto «Prueba T5 Validacion», backend y PostgreSQL reales:

| Acción | Resultado |
|---|---|
| Entrada de 5 (con vencimiento) | 25 a 30, «Lote registrado» |
| Salida de 2, tipo Consumo interno | 30 a 28 |
| Ajuste a 30 | Exige «Vencimiento del sobrante» (D73) con mensaje bajo el campo; con fecha: 28 a 30 |
| Historial filtrado por «cierre T5» | 3 movimientos con anterior y nueva correctas; Entrada verde, Consumo interno rojo, Ajuste ámbar |
| Tarjetas con ese filtro | Entradas 1, Salidas 1, Ajustes 1, Total 3 (sin filtro pasaron de 10/15/1/26 a 11/16/2/29 tras los tres movimientos) |
| Recarga de la página | Existencia 30 y los tres movimientos persisten |

## 17. Pruebas finales (re-ejecutadas)

| Comando | Resultado |
|---|---|
| `mvn.cmd verify` (backend, `lacava_test`) | 489 pruebas, 0 fallos, 0 errores, BUILD SUCCESS |
| `npm test -- --watch=false` | 49 archivos, 575 pruebas pasan |
| `npm run build` | Compila; solo avisos de presupuesto SCSS |
| Navegador (backend y PostgreSQL reales) | Escritorio 1272 y 1920 px, tablet 768 px, móvil 390 px sin desbordamiento de página; escenario de la sección 16 y persistencia tras recargar |

Regresiones: ninguna observada en las suites; no se eliminó ninguna prueba ni se modificaron reglas de negocio. Pedidos, Caja y el modo carta de Menú no se tocaron; sus pruebas siguen verdes.

## 18. Capturas finales adicionales
Carpeta `C:\Users\haper\AppData\Local\Temp\claude-chrome-screenshots-KiT1jA\`: formulario de ajuste con el vencimiento del sobrante `screenshot-1796081241088-25.jpg`; historial con los tres movimientos del escenario final (1272 px) `screenshot-1796081371606-26.jpg`; mensaje de rango inválido `screenshot-1796081381125-27.jpg`; detalle de movimiento «Ajuste» en móvil 390 px `screenshot-1796081457611-28.jpg`. Las de Productos y Movimientos a 1272 y 1920 px están en la sección 10.
