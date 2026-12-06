## Protocolo Obligatorio de Planificación y Confirmación (CRÍTICO)
1. **Nunca edites archivos ni ejecutes comandos de terminal de forma directa** sin antes presentar un plan y recibir mi aprobación explícita.
2. Antes de cualquier modificación, responde únicamente con:
   - **Diagnóstico:** Qué ocurre y por qué (explicado paso a paso desde los fundamentos).
   - **Plan de acción:** Lista numerada de los archivos exactos que vas a tocar y qué cambiarás en cada uno.
   - **Pregunta de confirmación:** Termina siempre preguntando *"¿Apruebas este plan para que aplique los cambios?"* y detente ahí.
3. Solo cuando yo responda aprobando el plan, aplica los cambios archivo por archivo.

# Proyecto: StockPyme Cloud
Sistema POS, control de inventario, abastecimiento y kardex en tiempo real.

## Stack Tecnológico
- **Backend:** Java 22 (OpenJDK 22) + Javalin en puerto 8080 + Jackson (`JavaTimeModule` para `LocalDateTime`).
- **Base de Datos:** PostgreSQL en Supabase mediante JDBC puro (`conexion.ConexionBD.conectar()`). Prohibido usar Hibernate, JPA o Spring.
- **Frontend:** Archivo único `resources/public/index.html` con Tailwind CSS (CDN), Lucide Icons, Chart.js y JavaScript Vanilla (`apiFetch` con header `X-User-Role`).

## Arquitectura por Paquetes
- `main.Main`: Registro de rutas REST `/api/*`, deserialización JSON con clases internas `*Request`, y filtro RBAC `app.before("/api/*", ...)` que exige `X-User-Role: ADMIN` en rutas de escritura/gestión.
- `controlador.*`: Puente limpio entre `Main` y los servicios/DAOs. No contiene SQL.
- `servicio.*`: Operaciones transaccionales críticas (`VentaService`, `CompraService`, `InventarioService`) usando `conexion.setAutoCommit(false)`, bloqueo pesimista `SELECT ... FOR UPDATE`, actualización de `producto.stock` e inserción en `movimiento_inventario` dentro de la misma transacción.
- `dao.*`: Consultas SQL parametrizadas con `PreparedStatement`.
- `modelo.*`: POJOs en camelCase mapeados a columnas snake_case de PostgreSQL (`producto`, `categoria`, `venta`, `detalle_venta`, `compra`, `detalle_compra`, `movimiento_inventario`, `usuario`).

## Reglas de Desarrollo y Estilo
1. **Integridad transaccional:** Toda operación que modifique `producto.stock` debe registrar su fila correspondiente en `movimiento_inventario` (`ENTRADA`, `SALIDA` o `AJUSTE`) dentro de la misma transacción JDBC y cerrar recursos correctamente.
2. **Seguridad y RBAC:** Al crear nuevos endpoints administrativos en `Main.java`, verifica que queden cubiertos por el filtro `app.before("/api/*", ...)` y usa `apiFetch()` en `index.html`.
3. **Explicaciones paso a paso:** Cuando propongas cambios o diagnostiques errores, explica primero la causa raíz y el flujo lógico capa por capa antes de mostrar el código.
4. **Idioma:** Nombres de clases, métodos y variables en español/camelCase consistente con el proyecto; respuestas, comentarios y mensajes de usuario en español.