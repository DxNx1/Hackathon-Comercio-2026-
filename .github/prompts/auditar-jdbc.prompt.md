---
mode: ask
description: Audita todas las clases DAO en src/dao en busca de fugas de recursos JDBC, inyección SQL, manejo de transacciones y errores silenciosos.
---

Actúa como un arquitecto Java senior especializado en JDBC y PostgreSQL/Supabase. Tu objetivo es auditar todas las clases ubicadas en `src/dao` junto con `src/conexion/ConexionBD.java` del proyecto StockPyme (Java 22).

### Reglas estrictas de ejecución (Importante)
1. **NO modifiques ningún archivo todavía.** Primero entrega únicamente el diagnóstico y el plan de corrección.
2. Analiza las clases DAO **una por una** para no saturar el contexto.
3. Explica cada hallazgo de forma lógica y paso a paso (qué falla, por qué ocurre en PostgreSQL/JDBC y cómo solucionarlo).

### Criterios de auditoría por cada clase DAO
Revisa cada método de cada DAO bajo estos 5 puntos:

1. **Seguridad (Inyección SQL):**
   - Verifica que todas las consultas con parámetros usen `PreparedStatement` con `?` y setters tipados (`setInt`, `setString`, `setBigDecimal`, etc.).
   - Marca como **CRÍTICO** cualquier uso de `Statement` o concatenación de strings (`+`) en queries SQL.

2. **Gestión de Recursos y Conexiones (`ConexionBD`):**
   - Verifica primero cómo `ConexionBD` entrega la conexión (si crea una nueva por llamada o reutiliza una instancia).
   - Comprueba que `PreparedStatement` y `ResultSet` estén siempre dentro de bloques `try-with-resources` (`try (...)`).
   - Si `ConexionBD` abre conexiones nuevas por consulta, verifica que `Connection` también se cierre con `try-with-resources` para evitar agotar el pool de Supabase. Si es conexión compartida, asegúrate de que ningún DAO la cierre por accidente.

3. **Integridad de Transacciones (ACID):**
   - En operaciones que modifican más de una tabla o afectan inventario/ventas/caja (ej. registrar salida/ajuste de stock), verifica si usan `conn.setAutoCommit(false)`, `conn.commit()` y `conn.rollback()` en el bloque `catch`.

4. **Manejo de Excepciones y Null Safety:**
   - Detecta bloques `catch (SQLException e)` vacíos o que solo imprimen `e.printStackTrace()` ocultando el fallo real a la capa `servicio` o `Main`.
   - Verifica el manejo de valores `NULL` de PostgreSQL (ej. `rs.wasNull()` al leer enteros/decimales) y uso correcto de `Optional` o retornos seguros.

5. **Consistencia con Modelos y Esquema:**
   - Verifica que los nombres de columnas en `ResultSet` coincidan en todas las consultas de una misma tabla y que los tipos de fecha/hora usen `java.time` (`LocalDate`, `LocalDateTime`, `Timestamp`) correctamente.

### Formato de salida esperado
1. **Tabla resumen:** Archivo | Método | Severidad (Crítico / Alto / Medio) | Problema detectado.
2. **Detalle técnico paso a paso:** Explicación breve de cada fallo encontrado, agrupado por clase DAO.
3. **Plan de acción:** Lista ordenada de qué DAO corregir primero y espera mi confirmación antes de escribir código.