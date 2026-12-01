# Contexto de traspaso: estabilización integral de La Cava

Fecha: 2026-12-01. Documento para que otro agente retome el trabajo sin releer la conversación. Fuentes de verdad del proyecto: `CLAUDE.md`, `docs/05-decisiones.md` (D76 a D78 son de este trabajo), `docs/10-auditoria-flujo-operativo.md` (el diagnóstico), `odd/tasks/estabilizacion-integral.md` (especificaciones S1 a S16, tareas T0 a T6 y bitácora).

## 1. Estado de las ramas (todo local, nada se ha subido ni fusionado a `main`)

| Rama | Commit | Contenido |
|---|---|---|
| `fix/lcv-estabilizacion-integral` | `92fdd1e` | Fase 1 (`fd5378d`), documentos (`4d7a9cb`) y Fase 2 |
| `fix/lcv-responsive-s15` | `f34da09` | Responsive S15. **No modificar** sin informar al dueño |
| `fix/lcv-fase3-caja` | `c5110d0` | Fase 3 (`7470cc4`) y corrección de concurrencia |
| `fix/lcv-estabilizacion-consolidada` | `71d2ec9` | Fase 3 + S15 integradas, arreglo del menú y del Historial (`d153bc5`). Aprobada por el dueño |
| `fix/lcv-fase4-menu-inventario` | `1ae597f` | Fase 4 (Menú e Inventario), aprobada por el dueño (código en `a3e70cb`) |
| `fix/lcv-fase5-regresion` | ver `git log` | Fase 5 (regresión integral, sin cambios de código). **Rama de trabajo actual**, pendiente de aprobación. Informe en `docs/12-regresion-integral-fase5.md` |

Punto de partida de todo: `origin/main` `6a39197`. Las ramas anteriores deben seguir en su commit.

## 2. Qué está hecho

- **Fase 1 (D76):** orden único de bloqueos y cabecera opcional `Idempotency-Key` en `POST /orders` y en el cobro (migración `V14`).
- **Fase 2 (D77):** `NEQUI` y `DAVIPLATA` como medios independientes; los `TRANSFER` anteriores a `V15` se conservan y se marcan como históricos («Transferencia sin especificar»); conciliación y cierre por balde (medio + marca).
- **Fase 3 (D78):** historial de turnos y de movimientos (solo ADMIN), observaciones del arqueo, conteo vigente (`COUNT_STALE`), cierre con cuentas abiertas con confirmación explícita, migración `V16`.
- **Corrección de concurrencia:** bloqueo consultivo de PostgreSQL (clave `CashService.ORDERS_LOCK_KEY`), compartido al crear o cancelar pedidos y exclusivo al abrir o cerrar caja.
- **S15:** botones, pastillas y tablas responsive; rail de iconos en tablet (701 a 1050 px).
- **Menú:** entrada «Historial de caja» solo ADMIN, resaltado exacto de la entrada activa.
- **Fase 4 (D79):** «Stock mínimo» solo en Inventario y opcional (`min_stock` sigue NOT NULL con 0 = sin mínimo; sin migración); `PUT /products` sin `minStock` conserva el valor; selector «Unidad de control» normalizado en el frontend (`UNIDAD` → «Unidad», valores desconocidos se conservan; sin cambio masivo de datos).
- **Pruebas en la rama de la Fase 4:** backend 547, frontend 634, build con exactamente 2 avisos SCSS previos (`menu-page.scss` 7.78 kB y `movement-history.scss` 5.84 kB; no deben crecer).

## 3. Pendiente

1. **Aprobación del dueño de la Fase 4** (`a3e70cb`). Los productos que ya tienen mínimo 5 lo conservan y siguen alertando por debajo de 5; limpiarlos es decisión del dueño, producto por producto desde Inventario. La etiqueta «Sin mínimo» de la tabla de Inventario solo está cubierta por pruebas (ningún producto local tiene mínimo 0 para verla en pantalla).
2. **Fase 5 (no empezada, requiere aprobación):** regresión integral final con Chrome (Menú → Pedido → Cuenta → Cobro → Caja → Arqueo) con capturas.
3. **Informe final y Pull Request:** lo decide el dueño. No hacer merge a `main`.
4. **Mejoras anotadas, no bloqueantes:** purga por antigüedad de `idempotency_key` (guarda la respuesta del cobro con datos del cliente); mapa por balde en `CountRequest` (hoy 5 campos de reportado); abrir y cerrar el diálogo tras un timeout genera una clave de idempotencia nueva (límite aceptado).
5. **Producción:** sin plan ni autorización. Antes de aplicar `V14`, `V15` y `V16` hace falta un respaldo verificable y autorización expresa del dueño.

## 4. Decisiones del dueño (no cambiarlas)

- Medios de pago: `CASH`, `NEQUI`, `DAVIPLATA`, `TRANSFER`, `CARD`. Nequi y Daviplata exigen referencia (máx. 40), validada en frontend y backend. `CARD` conserva el rótulo «Datáfono».
- `TRANSFER` histórico = «Transferencia sin especificar»; nuevo = «Transferencia». No reclasificar.
- Sin pagos parciales ni abonos. El efectivo esperado solo incluye efectivo físico.
- El descuento de inventario ocurre al crear el pedido (FEFO, devolución al cancelar). Nunca al cobrar ni al cerrar.
- Cierre con cuentas abiertas: advertencia con cantidad y valor, confirmación explícita, sin cobrar ni modificar las cuentas. Texto exacto: «Las cuentas permanecerán abiertas y pendientes de cobro. El cierre de caja no realizará ningún cobro ni modificará estas cuentas».
- La carrera entre el cierre y los pedidos debía **resolverse**, no documentarse como riesgo aceptado (resuelta).

## 5. Reglas de trabajo

- **Orquestación** (`CLAUDE.md`): el orquestador no escribe código de producción. Delegar en `developer` (Sonnet), `test-runner` (Haiku) y `hu-reviewer`. Un solo `./mvnw` a la vez (`lacava_test` es compartida).
- **Orden de bloqueos:** consultivo (compartido en crear o cancelar pedido; exclusivo en abrir o cerrar caja) → turno de caja → `dining_table` → pedidos → producto → lotes. No invertirlo.
- **Migraciones:** solo aditivas; nunca editar una ya aplicada (`V14`, `V15`, `V16`: el checksum de Flyway lo impide). La siguiente libre es `V17`.
- **Commits:** convencionales, con rutas explícitas (`git add <rutas>`), sin atribución de IA (regla de `~/.claude/CLAUDE.md`). **Nunca** incluir `backend/src/main/resources/application-local.yml`: es configuración local del dueño, protegida.
- **Archivos protegidos:** no modificar `application-local.yml`.
- **Prohibido en producción:** migrar, Flyway repair, borrar registros, copiar la base local, cambiar credenciales o desplegar.
- **Antes de una fase nueva:** línea base de pruebas, delegar, `test-runner` con la suite completa y `hu-reviewer` independiente; reportar con resultados reales y esperar aprobación.

## 6. Entorno local

- Base local de desarrollo: `lacava_inventario_fase1` (PostgreSQL local). Las migraciones `V14` a `V16` ya se aplicaron en ella; no es producción. Contiene datos de prueba de la auditoría: cuentas `ZZ-AUDIT-*`, pedidos y facturas asociadas, un pedido huérfano en `PENDING` y un turno abierto (#2) con un **conteo en cero guardado por error durante la validación visual** (abrir el diálogo de cierre parece guardar el conteo). La app no tiene borrado; limpiar exige resembrar.
- Servidores del dueño: backend `8081` y frontend `4201`. No detenerlos.
- Servidores de verificación del agente: backend `8091` y frontend `4291` (proxy hacia 8091). Arrancar el backend con `./mvnw spring-boot:run -Dspring-boot.run.profiles=local -Dspring-boot.run.arguments=--server.port=8091` desde `backend/`. No lanzar `clean verify` mientras corre: borra `target/`.
- Credenciales de demostración: las crea `LocalDataSeeder.seedUser` (perfil `local`); no se copian aquí.
- Validación responsive con Chrome: la ventana no se redimensiona; se emula cada ancho (360, 390, 768, 1280) con un iframe del mismo origen y se mide texto partido y desborde por script. La sesión vive en `localStorage` bajo la clave `lacava.session`.
- Si la extensión de Chrome se desconecta, reconectarla antes de seguir (tras reconectar, el id de pestaña cambia y el arnés se pierde).

## 7. Cómo recuperar este contexto

Memoria persistente (Engram), proyecto `la-cava-app`, tema `estabilizacion-integral/handoff`: buscar con `mem_search` «estabilización integral».
