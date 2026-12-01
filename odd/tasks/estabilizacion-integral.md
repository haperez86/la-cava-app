# Estabilización integral La Cava

Objetivo: implementar las correcciones de la auditoría integral por fases, sin reconstruir módulos. Rama: `fix/lcv-estabilizacion-integral` (desde `origin/main` 6a39197). Entrega: commits por fase, sin merge a main. Runner: `./mvnw verify` (backend), `npm test` y `npm run build` (frontend). Estrategia de entrega: `ask-on-risk`. Auditoría de referencia: `docs/10-auditoria-flujo-operativo.md` (solo lectura, no versionada).

## Specs

- S1 (medios de pago): "Mantener medios independientes: CASH, NEQUI, DAVIPLATA, TRANSFER, CARD." "Nequi y Daviplata deben distinguirse en cobros, facturas, caja, arqueo, conciliación e informes." "El efectivo esperado solo debe incluir movimientos de efectivo físico." "No crear movimientos de efectivo ficticios para pagos digitales."
- S2 (pagos parciales): "NO implementar pagos parciales ni abonos." Se mantiene el cobro completo.
- S3 (cierre con cuentas abiertas): advertencia con cantidad de cuentas abiertas, valor pendiente por cobrar, explicación de que las cuentas seguirán abiertas, confirmación explícita del administrador y opción de cancelar. "Permitir cerrar la caja después de confirmar. No cerrar ni cobrar automáticamente las cuentas."
- S4 (stock mínimo): "Retirar Stock mínimo del formulario de Menú. Conservarlo opcionalmente en Inventario. Mantener alertas de Inventario solo cuando exista un mínimo configurado. No eliminar indiscriminadamente `minStock` del modelo ni de la base de datos."
- S5 (inventario): "Mantener el descuento al crear el pedido. Preservar FEFO, trazabilidad por lote y devolución al cancelar cuando corresponda. Nunca descontar nuevamente al cobrar o cerrar la cuenta."
- S6 (Fase 1, carrera): "No se creen pedidos sobre cuentas ya cobradas o cerradas. La validación se realice dentro de la transacción. Los bloqueos sean consistentes. El descuento de inventario sea atómico con la creación del pedido."
- S7 (Fase 1, idempotencia): "Implementar idempotencia para evitar pedidos duplicados ante solicitudes concurrentes o reintentos. Revisar también la protección contra cobros duplicados."
- S8 (Fase 1, pruebas): cobrar y crear pedido simultáneamente; dos solicitudes idénticas de creación simultáneas; reintento después de timeout; dos cobros simultáneos; cancelación simultánea; verificar descuentos y devoluciones únicos.
- S9 (Fase 2, migración): "Crear una migración nueva. No modificar migraciones históricas. Preservar los registros existentes. Documentar cómo se interpretan los registros antiguos. Probar la migración localmente."
- S10 (Fase 3): cierre con cuentas abiertas; "Detección de movimientos posteriores al conteo"; "Protección del cierre frente a inconsistencias"; historial de turnos; consulta de turnos abiertos y cerrados; observaciones del arqueo; "Revisar los endpoints reportados: GET /cash/sessions, GET /cash/history"; "No duplicar fuentes de verdad financieras."
- S11 (Fase 4): "Corregir el selector de Unidad de control que aparece vacío al editar productos existentes. Verificar creación, edición y persistencia de productos. Preservar categorías, lotes, FEFO, entradas, salidas, ajustes e historial."
- S12 (Fase 5): regresión Menú → Pedido → Cuenta → Cobro → Caja → Arqueo con capturas de Chrome, solo en la base local de desarrollo.
- S14 (TRANSFER histórico, decisión 2026-12-01): "los cobros históricos registrados como `TRANSFER` deben conservarse como `TRANSFER`, sin reclasificarlos automáticamente como Nequi o Daviplata". "agrega una columna aditiva que permita identificar los cobros `TRANSFER` que ya existían antes de la migración." Históricos: marcados como históricos y mostrados como «Transferencia sin especificar»; nuevos `TRANSFER`: marcados como nuevos y mostrados como «Transferencia»; `NEQUI` y `DAVIPLATA` independientes. "No reclasifiques ni alteres los valores históricos." "La migración debe preservar todos los datos existentes y no afectar la integridad de cobros, facturas, movimientos de caja, arqueos e informes." La distinción debe verse en informes, caja, arqueos y conciliaciones.
- S15 (responsive, indicación 2026-12-01): "En la pantalla de Pedidos [...] el botón «Cancelar» aparece demasiado estrecho y el texto se divide en dos líneas («Cance» / «lar»). Corrige este comportamiento y revisa también las demás tablas y acciones de la aplicación en escritorio, tablet y móvil. Los botones deben conservar un ancho adecuado, los textos deben permanecer legibles y las columnas de acciones no deben comprimirse. En móvil, adapta la presentación cuando sea necesario, sin dañar el diseño actual de escritorio. Incluye pruebas o validaciones visuales de estos escenarios."
- S13 (protección): no modificar ni versionar `application-local.yml`, `docs/09-*`, `docs/Prompt_Agente_*`, `odd/tasks/insumos-recetas.md`, `docs/10-*`. Prohibido tocar producción (sin migraciones, sin Flyway repair, sin despliegue). Contradicción de negocio, migración incompatible o riesgo no contemplado: detenerse y consultar. No continuar a la fase siguiente con pruebas críticas fallidas.

## Tasks

- [x] T0 Línea base de pruebas (S13) · test-runner · backend 489, frontend 575, build OK
- [x] T1 Fase 1: carrera cobro-pedido + idempotencia + pruebas (S5-S8) · delegado `developer` · Risk: item 4 (concurrencia) y migración aditiva V14 · RED: 4 fallos y 2 errores (H1 reproducida en la iteración 0); GREEN: suite completa backend 496, frontend 578, build OK; hu-reviewer APROBADO · commit: ver `git log` (feat(orders): bloqueo de cuenta e idempotencia)
- [ ] T2 Fase 2: medios de pago NEQUI/DAVIPLATA + marca de TRANSFER histórico (S1, S9, S14) · delegado `developer` · Risk: item 1 y 3 (formato persistido, contrato) · RED: migración sin V15 falla (`legacy_transfer` inexistente); GREEN: suite completa backend 512, frontend 596, build OK; PaymentMethodsMigrationTest migra V14→V15 con datos históricos; hu-reviewer APROBADO · commit: ver `git log` (feat(billing): Nequi, Daviplata y marca de TRANSFER histórico)
- [x] T6 Responsive transversal (S15) · delegado `developer` en la rama `fix/lcv-responsive-s15` (desde la de estabilización) · medido con iframe a 360/390/768/1280: botones y pastillas partidos eliminados, tablas con scroll controlado, rail de iconos en 701-1050 px; frontend 598 pruebas y build OK sin avisos nuevos · commit: ver `git log` de esa rama · pendiente de aprobación del dueño antes de la Fase 3
- [ ] T3 Fase 3: caja y arqueo (S2, S3, S10) · delegado `developer` · Risk: item 3 · commit: pendiente
- [ ] T4 Fase 4: Menú e Inventario (S4, S11) · delegado `developer` · commit: pendiente
- [ ] T5 Fase 5: regresión integral con Chrome (S12) · inline · commit: pendiente

Ruta de cada tarea: un solo `developer` por fase (las fases comparten archivos y numeración de migraciones, no hay unidades independientes en paralelo). Verificación por fase: `test-runner`, luego `hu-reviewer`.

## Log

- L1 (2026-12-01, usuario): autorización de implementación de la estabilización integral (texto completo en la conversación; specs S1-S13 lo citan literal).
- L2 (2026-12-01): rama creada desde `origin/main` 6a39197 con los cambios locales del usuario sin commit ni stash; upstream de la rama removido para evitar un push accidental a main.
- L3: línea base verde (backend 489, frontend 575, build OK con 2 avisos SCSS previos).
- L5: Fase 2 hecha (commit propio). Supuestos registrados en D77: referencia obligatoria para Nequi/Daviplata; CARD conserva «Datáfono». Pendientes menores: mapa por balde en `CountRequest` (hoy 5 campos de reportado); la reversión manual de V15 está documentada en docs/02-modelo-datos.md (no se editó V15 para no alterar su checksum).
- L4: Fase 1 hecha. Pendientes no bloqueantes anotados por la revisión: purga por antigüedad de `idempotency_key` (guarda la respuesta completa del cobro, con datos del cliente); reabrir el diálogo tras un timeout genera una clave nueva (límite aceptado para pedidos; en cobro lo cubre el 409 sin saldo); `KEY_IN_PROGRESS` sin prueba.
