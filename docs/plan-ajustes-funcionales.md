# Plan de ajustes funcionales – La Cava

> **Documento de referencia del proyecto**  
> **Ubicación sugerida en el repositorio:** `docs/plan-ajustes-funcionales.md`  
> **Propósito:** definir el alcance, el orden de ejecución y los criterios de aceptación de los ajustes solicitados para La Cava.

## 1. Objetivo general

Implementar mejoras en los módulos de Pedidos, Caja, Menú, Combos, Inventario e Informes para facilitar las consultas por fecha, permitir la configuración de combos con productos seleccionables, reutilizar preparaciones y mejorar el control de inventario mediante unidades, porciones y shots.

Los cambios deben integrarse con la arquitectura y las funcionalidades existentes, evitando duplicar lógica o generar regresiones.

## 2. Alcance funcional

### Fase 1. Filtros por fechas

#### 2.1. Módulo de Pedidos

- Al ingresar al módulo, mostrar únicamente los pedidos del día actual.
- Incorporar filtros de calendario **Desde** y **Hasta**.
- Permitir consultar un día específico o un rango de fechas.
- Actualizar los resultados de acuerdo con el período seleccionado.
- Conservar los filtros, estados, acciones y demás funcionalidades actuales del módulo.

#### 2.2. Módulo de Caja – Facturas emitidas

- Al ingresar a la sección **Facturas emitidas**, mostrar únicamente las facturas emitidas durante el día actual.
- Incorporar filtros **Desde** y **Hasta**.
- Permitir consultar facturas de días anteriores y rangos de fechas.
- Utilizar la fecha de emisión de la factura para filtrar los resultados.
- Conservar las funcionalidades actuales de caja.

#### 2.3. Módulo de Informes – Detalle de cuentas

- Mostrar por defecto el detalle de las cuentas del día actual.
- Incorporar un filtro de calendario para seleccionar una fecha o un rango de fechas.
- Actualizar el detalle y los totales de acuerdo con el período consultado.
- Conservar los cálculos y criterios actuales del informe, salvo los cambios necesarios para aplicar el filtro.

#### Criterios técnicos comunes

- Implementar el filtrado tanto en frontend como en backend; no cargar todo el histórico para filtrarlo únicamente en el navegador.
- Validar fechas iniciales y finales, incluyendo rangos inválidos.
- Revisar la zona horaria y los límites del día para que las consultas correspondan al día operativo esperado.
- Mantener paginación y ordenamiento existentes, cuando apliquen.

### Fase 2. Configuración de combos y selección de componentes

#### 2.4. Componentes fijos y seleccionables

Permitir configurar los componentes de cada combo en dos modalidades:

**Componentes fijos:** elementos que siempre forman parte del combo. Ejemplos: tapa española, mini choripán, patacones con guacamole o arepitas con chorizo.

**Componentes seleccionables:** alternativas entre las que el usuario elige al momento de tomar el pedido. Ejemplos: una cerveza permitida, un vino de preferencia, una soda Hatsu o un bocado a elección.

Cada combo debe mostrar únicamente las opciones que se hayan asociado y habilitado para ese combo. No debe cargar ni mostrar todos los insumos del inventario como opciones genéricas.

#### 2.5. Ejemplo: combo “Cerveza y tapa”

- El combo permanece como un producto de la categoría de combos.
- Conserva el precio definido para el combo.
- La cerveza no queda fijada de antemano.
- Al tomar el pedido, el usuario selecciona una cerveza entre las referencias habilitadas para ese combo.
- El pedido conserva la referencia de cerveza seleccionada.
- El inventario descuenta la cerveza realmente seleccionada y los componentes fijos correspondientes.

#### 2.6. Preparaciones reutilizables: tapas y tabla de quesos

- Permitir registrar la tabla mini de quesos como producto o preparación independiente en el menú.
- Permitir definir los insumos que la componen y las cantidades utilizadas.
- Permitir venderla individualmente.
- Permitir asociar la misma preparación a uno o varios combos.
- Cuando se venda individualmente o como parte de un combo, identificar sus componentes para el descuento de inventario.
- Aplicar el mismo enfoque a otras tapas y acompañamientos que deban reutilizarse.
- Evitar duplicar la definición de una misma preparación cuando se utiliza en varios productos o combos.

### Fase 3. Inventario por unidades, porciones y shots

#### 2.7. Control por unidades y porciones

Ampliar el control de inventario para insumos que se compran en una presentación y se consumen en porciones, por ejemplo quesos, charcutería, frutas y otros productos similares.

La información operativa debe contemplar:

- Insumo o producto.
- Unidades y presentación registrada, por ejemplo `500 gr` o `750 gr`.
- Número de porciones disponibles u obtenidas de esa presentación.
- Cantidad de porciones que consume cada preparación o producto.

**La estructura solicitada debe mostrar únicamente las columnas Unidades y Porciones.** La referencia visual entregada por el cliente incluye una tercera columna de costo por porción, pero esa columna no forma parte de este requerimiento.

Ejemplo de presentación:

| Unidades | Porciones |
|---:|---:|
| 500 gr | 32 |
| 500 gr | 32 |
| 230 gr | 25 |
| 750 gr | 4 |
| 400 gr | 5 |

No implementar costo por porción, fórmula de costo por porción, columna de costo por porción ni reportes basados en ese cálculo.

#### 2.8. Control de licores por shots

Para los licores, permitir registrar y controlar el consumo por shots:

- Producto o licor.
- Presentación o unidad de inventario.
- Cantidad de unidades disponibles.
- Cantidad de shots que representa cada unidad o presentación.
- Shots disponibles y consumidos.
- Cantidad de shots utilizados por cada producto o preparación.

El consumo debe descontarse de la referencia de licor correspondiente. No incluir cálculos de costo por shot como parte de este alcance.

#### 2.9. Descuento automático de inventario

Al registrar una venta:

- Identificar los componentes fijos y seleccionables del producto o combo.
- Resolver la selección realizada en el pedido.
- Descontar las unidades, porciones o shots que correspondan a cada componente.
- Registrar los movimientos de inventario según los mecanismos existentes.
- Actualizar las existencias disponibles.
- Evitar descuentos duplicados al reintentar o procesar más de una vez una misma operación.
- Mantener trazabilidad entre la venta y los movimientos generados.

Ejemplo: si una tabla utiliza cuatro tipos de queso, el sistema debe descontar las porciones configuradas de cada queso. Si el cliente elige una cerveza específica en un combo, se debe descontar esa referencia y no otra.

### Fase 4. Configuración de la carta de combos

Configurar los siguientes ocho combos tomando como base la carta suministrada por el cliente.

**Precios indicados:** combos generales a `$15.000 COP`; alternativa sin alcohol a `$13.000 COP`.

| N.º | Combo | Componentes o selección |
|---:|---|---|
| 1 | Copa de vino | Vino de preferencia + tabla mini de quesos, frutas, charcutería y frutos secos. |
| 2 | Cerveza | Cerveza seleccionable + tapa española. |
| 3 | Bebida de temporada | Bebida de temporada sugerida por el chef. |
| 4 | Sangría argentina | Sangría + mini choripán. |
| 5 | Cuba libre | Cuba libre + patacones con guacamole y pico de gallo. |
| 6 | Guaro tropical | Aguardiente con frutas tropicales + arepitas con chorizo en melao. |
| 7 | Vino caliente | Vino tinto caliente + tabla mini de quesos, frutas, charcutería y frutos secos. |
| 8 | Alternativa sin alcohol | Soda Hatsu seleccionable + un bocado a elección. |

Conservar las categorías comerciales de la carta:

- Todos.
- Vino.
- Cerveza.
- Cócteles.
- Sin alcohol.

Cada combo debe permitir administrar, según corresponda, nombre, descripción, categoría, precio, estado, componentes fijos y grupos de opciones seleccionables. Las opciones disponibles deben configurarse por combo y no derivarse automáticamente de todos los insumos del inventario.

La carta suministrada no define todas las referencias concretas que estarán disponibles en cada selector. Esas referencias deberán configurarse con los productos reales existentes en el menú, una vez auditado el catálogo.

### Fase 5. Pruebas y validación integral

#### 2.10. Pruebas de filtros

- Pedidos: carga inicial del día actual, búsqueda por fecha y búsqueda por rango.
- Caja: carga inicial de facturas emitidas hoy y consulta histórica por fecha o rango.
- Informes: detalle de cuentas del día y consultas por calendario.
- Verificar que los datos y totales correspondan al período seleccionado.

#### 2.11. Pruebas de combos

- Selección de cerveza en “Cerveza y tapa”.
- Restricción de opciones a las referencias configuradas para el combo.
- Selección de vino, bebida y bocado cuando corresponda.
- Validación de componentes fijos y seleccionables.
- Venta individual de la tabla de quesos.
- Uso de una misma preparación en más de un combo.
- Descuento correcto de los componentes de cada venta.

#### 2.12. Pruebas de inventario

- Registro de unidades y presentaciones.
- Registro y consulta de porciones.
- Registro y consulta de shots.
- Descuento de porciones y shots al vender.
- Actualización de existencias y registro de movimientos.
- Prevención de descuentos duplicados.
- Validación de ventas individuales y ventas mediante combos.
- Confirmación de que no se agregó costo por porción ni costo por shot.

#### 2.13. Validación técnica

- Ejecutar las pruebas automatizadas del backend.
- Ejecutar las pruebas del frontend.
- Verificar las migraciones de base de datos.
- Revisar permisos y seguridad.
- Validar integridad y consistencia de los movimientos de inventario.
- Comprobar que no existan regresiones en los módulos actuales.
- Documentar archivos modificados, decisiones técnicas, pruebas y pendientes.

## 3. Orden de ejecución

| Orden | Fase | Resultado esperado |
|---:|---|---|
| 1 | Filtros por fechas | Pedidos, facturas emitidas y detalle de cuentas consultables por fecha, con el día actual como valor inicial. |
| 2 | Configuración de combos | Componentes fijos, componentes seleccionables y preparaciones reutilizables. |
| 3 | Inventario | Control operativo por unidades, porciones y shots, con descuentos trazables. |
| 4 | Carta comercial | Ocho combos configurados con sus categorías, precios y opciones. |
| 5 | Pruebas integrales | Flujos verificados y documentación actualizada. |

## 4. Condiciones y restricciones de desarrollo

1. Antes de modificar código, auditar la arquitectura y el estado actual del repositorio.
2. Revisar los módulos, entidades, servicios, controladores, componentes frontend, pruebas y migraciones relacionados con este alcance.
3. Identificar qué funcionalidades ya existen y reutilizarlas cuando corresponda.
4. No duplicar ni reemplazar innecesariamente los mecanismos actuales de pedidos, ventas o inventario.
5. No eliminar ni alterar información existente sin una migración justificada y revisada.
6. Diseñar migraciones incrementales y compatibles con la base de datos actual.
7. No realizar cambios fuera del alcance descrito en este documento sin autorización.
8. No realizar despliegues ni modificaciones en producción sin autorización.
9. Ejecutar y documentar las pruebas de cada fase antes de darla por terminada.
10. Informar archivos modificados, migraciones, pruebas ejecutadas, resultados, riesgos y pendientes.
11. Mantener este documento como referencia del alcance. Si se aprueba un cambio de alcance, actualizarlo explícitamente y registrar qué cambió.

## 5. Primera tarea para el agente de código: auditoría

La primera intervención debe ser exclusivamente de análisis. **No modificar código, no crear migraciones y no realizar commits durante esta auditoría.**

Revisar:

1. Arquitectura actual del backend y frontend.
2. Módulos de pedidos, caja, informes, menú, combos e inventario.
3. Entidades y relaciones de productos, preparaciones, combos e inventario.
4. Migraciones de base de datos existentes.
5. Mecanismo actual de descuento de inventario al registrar ventas.
6. Idempotencia, transacciones y manejo de reintentos en el proceso de venta.
7. Pruebas automatizadas existentes y cobertura relevante.

Entregar un diagnóstico que indique:

- Funcionalidades ya implementadas.
- Componentes reutilizables.
- Cambios necesarios en backend y frontend.
- Posibles migraciones de base de datos.
- Riesgos de regresión y compatibilidad.
- Dependencias entre fases.
- Orden técnico recomendado para implementar el alcance.
- Archivos y pruebas que probablemente estarán involucrados.

Una vez revisado y aprobado el diagnóstico, iniciar la implementación por fases, respetando el orden acordado.

## 6. Criterio general de finalización

El trabajo se considerará terminado cuando los tres filtros operativos funcionen con el día actual como vista inicial, los combos permitan seleccionar únicamente sus opciones configuradas, las preparaciones puedan reutilizarse individualmente y en combos, y el inventario descuente correctamente unidades, porciones y shots según lo vendido.

El control de inventario de este alcance **no incluye costo por porción ni costo por shot**.

## 7. Registro de avance

Este registro no modifica el alcance de las secciones anteriores. El detalle de trazabilidad está en `docs/13-avance-ajustes-funcionales.md`.

| Fase | Estado | Requisitos | Referencia |
|---|---|---|---|
| 1. Filtros por fechas | Aprobada (2026-12-10) | 2.1, 2.2, 2.3 y criterios comunes cumplidos | `de0bb01` |
| 3. Inventario por unidades, porciones y shots | Aprobada (2026-12-10) | 2.7 y 2.8 cumplidos; 2.9 **parcial** (el descuento de componentes de combos depende de la Fase 2) | `b09f7a2`, `c77cb8d`, `f8ee591` |
| 2. Combos | Aprobada (2026-12-10); validación manual local pendiente antes de la Fase 4 | 2.4, 2.5, 2.6 cumplidos; 2.9 cerrado | `752a421`, `9520219`, `1ab64de`, `b38dbaa`, `fd00570` |
| 4. Carta de combos | **Cerrada por el dueño (2026-12-10) con alcance parcial**: 3 de 8 combos configurados con datos de desarrollo (1, 2 y 8); los combos 3, 4, 5, 6 y 7 quedan pendientes de datos reales | Mecanismo validado (§2.4 a §2.6 sobre la carta); marca `requires_recipe` (D83, V23) | `919c7f0`, `11eb40a`, `af504d6` (los datos de desarrollo viven solo en la base local) |
| 5. Pruebas integrales | Pendiente | 2.10 a 2.13 | — |

El orden de ejecución aprobado por el dueño es 1 → 3 → 2 → 4 → 5 (invierte las fases 2 y 3 de la tabla del §3, sin cambiar el alcance). Ningún despliegue está autorizado.
