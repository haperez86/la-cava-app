# La Cava — Prompt de implementación del inventario (Fase 1)

> **Objetivo:** implementar el módulo de inventario de productos dentro de la aplicación existente de La Cava, con control de existencias y trazabilidad mediante un historial persistente de movimientos.
>
> **Modo de trabajo obligatorio:** primero diagnosticar y proponer el plan técnico. No modificar código hasta presentar el diagnóstico y recibir aprobación.

## 1. Decisión de alcance

La implementación se realizará por etapas.

### Fase 1 — implementar ahora

- Catálogo de productos.
- Administración de categorías.
- Existencias actuales y stock mínimo.
- Registro de entradas.
- Registro de salidas manuales.
- Ajustes por conteo físico.
- Historial persistente, consultable y de solo lectura.
- Descuento de productos vendidos directamente desde el módulo Pedidos, únicamente si el flujo actual permite identificar con certeza el evento de venta confirmada.

### Fase 2 — fuera del alcance actual

No implementar en esta fase:

- Recetas o composición de platos.
- Relación de ingredientes con platos del menú.
- Descuento automático de ingredientes al vender platos.
- Consumo de ingredientes por preparación o porción.
- Cálculo de costo por porción, costo de recetas o rentabilidad de platos.

**Regla principal:** en Fase 1 el inventario controla productos y sus existencias. No se debe convertir este módulo en un inventario de ingredientes asociado a recetas.

## 2. Material de referencia

Utiliza estos archivos como referencia funcional y visual:

1. `La_Cava_Diseno_Flujo_Inventario_Fase_1.pdf` — documento de diseño y flujo.
2. `La_Cava_Diseno_Flujo_Inventario_Fase_1.docx` — versión editable del diseño.
3. `la_cava_inventario_fase1_demo_historial_actualizada.html` — demo visual y funcional de referencia.
4. `INVENTARIO DE INGREDIENTES 2.pdf` — antecedente de información de compras. No copiar su planteamiento de recetas, porciones o costos por preparación.

La demo HTML sirve para entender pantallas, navegación, formularios, filtros y comportamiento esperado. **No impone la arquitectura técnica**. No reutilices `localStorage` como persistencia de producción: la aplicación debe usar su backend y base de datos actuales.

Los datos del PDF de compras deben validarse con el negocio antes de cargarse definitivamente. Solo considerar datos de productos que puedan confirmarse: nombre, categoría, unidad/presentación, costo de compra y lugar de compra/proveedor.

## 3. Primera tarea: diagnóstico obligatorio

Antes de editar archivos, inspecciona el repositorio y documenta:

### 3.1 Arquitectura y convenciones

- Stack y versiones de frontend y backend.
- Estructura de carpetas y módulos.
- Modelo de persistencia y herramienta de migraciones.
- Convenciones de nombres, DTOs, validaciones, manejo de errores y respuestas API.
- Autenticación, autorización y obtención del usuario actual.
- Estrategia de transacciones.
- Componentes visuales, estilos y patrones de formularios/tablas.
- Pruebas existentes y comandos para ejecutarlas.

### 3.2 Flujo de Pedidos y ventas

Inspecciona el código real para identificar:

- Cómo se crea y actualiza un pedido.
- Qué estados puede tener.
- Cuál transición representa una venta confirmada.
- Qué sucede cuando se cancela un pedido.
- Si existen devoluciones o reversos.
- Cómo se identifican los productos vendidos directamente y los ítems de pedido.

No inventes estados ni asumas que crear un pedido equivale a confirmar una venta.

### 3.3 Entrega del diagnóstico

Presenta antes de implementar:

1. Resumen de arquitectura actual.
2. Flujo real de Pedidos y evento propuesto para descontar inventario, con evidencia de código.
3. Modelo de datos propuesto y restricciones.
4. Endpoints/servicios/componentes propuestos.
5. Archivos que crearías o modificarías.
6. Estrategia de pruebas.
7. Riesgos, dudas y decisiones que requieren confirmación.

**Detente y espera aprobación** antes de cambios en Pedidos, migraciones compartidas o modificaciones estructurales.

## 4. Requerimientos funcionales

### 4.1 Productos

La pantalla debe permitir:

- Listar productos.
- Buscar por nombre.
- Filtrar por categoría y estado de inventario.
- Crear y editar productos.
- Activar/desactivar productos, según los patrones actuales de la aplicación.

Datos mínimos a adaptar al modelo existente:

- Nombre.
- Categoría.
- Unidad de control.
- Presentación de compra.
- Costo de compra.
- Lugar de compra o proveedor.
- Existencia actual.
- Stock mínimo.
- Estado activo/inactivo.

Reglas:

- No permitir nombres vacíos.
- Validar categoría activa.
- No modificar la existencia directamente al editar el producto.
- Las variaciones de existencia deben registrarse mediante movimientos.
- Si al crear un producto se permite indicar existencia inicial mayor que cero, generar también un movimiento de apertura/entrada inicial dentro de la misma transacción.
- No asumir que todas las unidades son enteras. Revisar si el negocio requiere cantidades decimales (por ejemplo, peso o volumen).

### 4.2 Categorías

Permitir:

- Crear categorías.
- Editar nombre y descripción.
- Activar/desactivar.
- Eliminar solo cuando no existan productos asociados.

Reglas:

- Evitar duplicados ignorando mayúsculas/minúsculas y espacios innecesarios.
- No permitir eliminar una categoría con productos asociados.
- Informar cuántos productos están asociados y orientar a reasignarlos o desactivar la categoría.
- Las categorías inactivas no deben estar disponibles para nuevos productos, pero deben conservarse en la información histórica.

### 4.3 Tipos de movimiento

Implementar los siguientes tipos:

| Tipo | Código sugerido | Efecto en existencia | Ejemplo |
|---|---|---:|---|
| Entrada | `IN` | Suma | Compra o recepción de producto |
| Salida manual | `OUT` | Resta | Merma, daño, consumo interno u otro motivo |
| Venta directa | `SALE` | Resta | Producto vendido directamente desde Pedidos |
| Ajuste | `ADJUSTMENT` | Ajusta al conteo real | Diferencia detectada en inventario físico |

En ajustes, el usuario informa la existencia real contada. El sistema calcula la diferencia entre existencia anterior y nueva. Debe conservarse el signo del delta para saber si el ajuste aumentó o disminuyó el stock.

### 4.4 Registro de movimientos

Cada movimiento debe almacenar, como mínimo:

- ID.
- Producto.
- Tipo de movimiento.
- Cantidad o delta.
- Existencia anterior.
- Existencia nueva.
- Fecha y hora.
- Usuario responsable.
- Motivo u observación.
- Origen: manual, pedido, apertura o ajuste.
- Referencia externa, cuando aplique (pedido e ítem del pedido).
- Referencia al movimiento original cuando sea un reverso/compensación.

Reglas:

- Entrada y salida requieren cantidad mayor que cero.
- Motivo obligatorio en movimientos manuales.
- No permitir salida mayor que la existencia disponible.
- No permitir existencia negativa, salvo que exista una regla de negocio actual, explícita y aprobada.
- La actualización de existencia y la inserción del movimiento deben ejecutarse atómicamente en una transacción.
- El usuario responsable se obtiene de la sesión autenticada en backend; nunca confiar en un `userId` arbitrario enviado por frontend.

### 4.5 Historial persistente de movimientos

El historial es un requisito central, no un registro temporal ni una lista calculada en el navegador.

Debe existir una pantalla o sección claramente identificada como **Historial de movimientos**, disponible desde el módulo de Inventario.

Mostrar una fila por cada movimiento con:

- Fecha y hora.
- Producto.
- Tipo.
- Cantidad con signo (`+` para entrada; `−` para salida; en ajuste indicar si subió o bajó).
- Existencia anterior.
- Existencia nueva.
- Motivo u observación.
- Origen o referencia (por ejemplo, número de pedido).
- Usuario responsable.

Filtros mínimos:

- Texto/producto.
- Tipo de movimiento.
- Fecha desde.
- Fecha hasta.

Reglas de integridad:

- El historial debe persistir en la base de datos y sobrevivir al cierre de sesión, recarga del navegador y acceso desde otro dispositivo autorizado.
- El historial es de solo lectura: no permitir editar ni borrar movimientos desde UI ni endpoints ordinarios.
- Una corrección debe generar un nuevo movimiento compensatorio, enlazado al movimiento original cuando corresponda.
- Los movimientos de productos posteriormente desactivados deben seguir visibles.
- Ordenar por fecha/hora descendente por defecto.
- Paginar en backend si el volumen de datos lo requiere; no descargar indefinidamente todo el historial.
- Evitar que los filtros oculten o alteren los datos originales.

### 4.6 Integración con Pedidos — productos vendidos directamente

Solo integrar si el diagnóstico demuestra el evento correcto.

- Descontar exclusivamente productos configurados como inventariables y vendidos directamente.
- No descontar ingredientes de platos ni productos compuestos en esta fase.
- Vincular el movimiento al pedido y al ítem correspondiente.
- Garantizar idempotencia: dobles clics, reintentos o eventos duplicados no deben duplicar el descuento.
- Utilizar una restricción única o mecanismo equivalente por pedido/ítem/tipo de movimiento.
- Actualizar stock y crear movimiento en una transacción consistente con el flujo de pedido, de acuerdo con las capacidades del sistema.
- Si una venta ya descontada se cancela o devuelve, crear un movimiento compensatorio de entrada, vinculado al movimiento original. Nunca borrar el movimiento original.
- Si no se puede identificar con seguridad el momento de confirmación, no implementar el descuento automático todavía. Documentar la duda y solicitar decisión.

### 4.7 Estados de inventario

Usar un criterio único en tabla, dashboard y filtros:

- **Disponible:** existencia actual mayor que stock mínimo.
- **Stock bajo:** existencia actual mayor que cero y menor o igual al stock mínimo.
- **Agotado:** existencia actual igual a cero.

## 5. Modelo de datos de referencia

Adaptar los nombres y tipos al stack y convenciones reales. No copiar el modelo ciegamente.

### Product

- `id`
- `name`
- `categoryId`
- `controlUnit`
- `purchasePresentation`
- `purchaseCost`
- `supplier` o `purchasePlace`
- `currentStock`
- `minimumStock`
- `active`
- `createdAt`
- `updatedAt`

### Category

- `id`
- `name`
- `description`
- `active`
- `createdAt`
- `updatedAt`

### InventoryMovement

- `id`
- `productId`
- `type`
- `quantity` o `delta`
- `previousStock`
- `newStock`
- `reason`
- `userId`
- `origin`
- `referenceType`
- `referenceId`
- `orderId` / `orderItemId` si aplica
- `reversalOfMovementId` si es compensatorio
- `createdAt`

Consideraciones:

- Definir precisión decimal adecuada a las unidades que realmente utiliza el negocio.
- Agregar índices para producto, fecha, tipo y referencias de pedido.
- Agregar restricción de unicidad para evitar doble descuento de un mismo ítem vendido.
- Definir claves foráneas y reglas de borrado que preserven el historial. No permitir que borrar un producto elimine sus movimientos.

## 6. Seguridad y permisos

- Reutilizar autenticación y autorización actuales.
- Restringir creación/edición de productos y categorías a roles autorizados.
- Restringir registro de entradas, salidas y ajustes a roles autorizados.
- Consultar historial según permisos actuales.
- Obtener el usuario desde el contexto autenticado en backend.
- Validar en backend todas las reglas de negocio; las validaciones frontend son complementarias.
- No exponer endpoints para editar o borrar movimientos históricos.

## 7. Criterios de aceptación

La implementación se considera lista solo si se verifica:

1. CRUD de categorías y validación de duplicados.
2. Bloqueo de eliminación de categorías con productos asociados.
3. CRUD de productos sin edición directa de existencia.
4. Creación con stock inicial genera movimiento de apertura.
5. Entrada incrementa existencia y queda en historial.
6. Salida manual decrementa existencia y queda en historial.
7. Salida superior al stock disponible se rechaza sin cambios parciales.
8. Ajuste conserva existencia anterior, nueva y delta correcto.
9. Historial permite filtrar por producto/texto, tipo y rango de fechas.
10. Historial persiste en base de datos y se consulta al recargar o desde otra sesión autorizada.
11. Cada movimiento registra fecha/hora, usuario, motivo y origen.
12. No existen operaciones ordinarias para editar o eliminar movimientos.
13. Venta directa confirmada genera un solo movimiento por ítem incluso con reintentos.
14. Cancelación/devolución posterior genera compensación una sola vez, si el flujo actual lo soporta.
15. Dashboard y tabla reflejan correctamente disponible, stock bajo y agotado.
16. Pruebas cubren reglas, transacciones, idempotencia y permisos.
17. No se descuenta inventario de ingredientes al vender platos en Fase 1.

## 8. Pruebas requeridas

Crear o adaptar pruebas para:

- Validaciones de producto y categoría.
- Duplicidad de categoría.
- Protección de categorías asociadas.
- Entrada, salida y ajuste.
- Stock insuficiente.
- Rollback si falla la inserción del movimiento.
- Persistencia y filtros del historial.
- Inmutabilidad del historial.
- Usuario autenticado.
- Idempotencia en ventas.
- Reverso/compensación.
- Permisos por rol.

Ejecutar los comandos reales del proyecto (lint, build, pruebas unitarias e integración) y reportar sus resultados sin inventar éxitos.

## 9. Restricciones técnicas

- No agregar dependencias ni cambiar versiones sin autorización.
- No refactorizar módulos no relacionados.
- No sustituir la aplicación existente por la demo HTML.
- No usar `localStorage` como almacenamiento definitivo.
- No alterar el flujo de Pedidos sin aprobación.
- No desarrollar recetas, ingredientes por plato ni costos por porción.
- No borrar movimientos históricos.
- No declarar una funcionalidad terminada sin pruebas y evidencia.

## 10. Entregables del agente

1. Diagnóstico del repositorio y flujo de Pedidos.
2. Plan técnico y archivos afectados.
3. Propuesta de entidades y migración.
4. Backend: modelos, DTOs, validaciones, servicios transaccionales, repositorios y endpoints.
5. Frontend: productos, categorías, registro de movimientos e historial.
6. Integración con Pedidos, solo si el evento de venta es verificable y está aprobado.
7. Pruebas automatizadas y evidencia de ejecución.
8. Documentación de endpoints, reglas y decisiones.
9. Resumen final de archivos modificados, pruebas ejecutadas, resultados y riesgos pendientes.

---

## Instrucción inicial para el agente

**Empieza únicamente por el diagnóstico.** Inspecciona el repositorio, revisa el flujo real de Pedidos y presenta el plan técnico con archivos afectados, riesgos y dudas. No implementes todavía ni modifiques el flujo de Pedidos. Espera aprobación explícita antes de continuar.
