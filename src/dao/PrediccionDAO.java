package dao;

import conexion.ConexionBD;
import modelo.MetricaReposicion;
import modelo.PuntoPrediccion;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class PrediccionDAO {

    public List<MetricaReposicion> listarMetricasPriorizadas(Integer tiendaIdFiltro) {
        String sqlBase = """
            WITH demanda AS (
                SELECT m.*,
                       CASE WHEN m.dias_hasta_quiebre > 0
                            THEN GREATEST(COALESCE(m.stock_actual_estimado, 0), 0)
                                 / m.dias_hasta_quiebre
                            ELSE 0 END AS demanda_diaria,
                       SUM(CASE WHEN m.dias_hasta_quiebre > 0
                                THEN GREATEST(COALESCE(m.stock_actual_estimado, 0), 0)
                                     / m.dias_hasta_quiebre
                                ELSE 0 END)
                           OVER (PARTITION BY m.tienda_id) AS demanda_total,
                       SUM(CASE WHEN m.dias_hasta_quiebre > 0
                                THEN GREATEST(COALESCE(m.stock_actual_estimado, 0), 0)
                                     / m.dias_hasta_quiebre
                                ELSE 0 END)
                           OVER (PARTITION BY m.tienda_id
                                 ORDER BY CASE WHEN m.dias_hasta_quiebre > 0
                                               THEN GREATEST(COALESCE(m.stock_actual_estimado, 0), 0)
                                                    / m.dias_hasta_quiebre
                                               ELSE 0 END DESC, m.familia
                                 ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS demanda_acumulada
                FROM metricas_reposicion m
            )
            SELECT id, tienda_id, tienda_nombre, familia,
                   CASE WHEN demanda_total <= 0 THEN clasificacion_abc
                        WHEN demanda_acumulada - demanda_diaria < demanda_total * 0.80 THEN 'A'
                        WHEN demanda_acumulada - demanda_diaria < demanda_total * 0.95 THEN 'B'
                        ELSE 'C' END AS clasificacion_abc,
                   stock_actual_estimado, stock_minimo_dinamico, punto_reorden,
                   cantidad_reponer, dias_hasta_quiebre, venta_perdida_total,
                   diagnostico_rotacion, accion_sugerida, ocultar_en_online
            FROM demanda
            """;
        String sql = tiendaIdFiltro != null
                ? sqlBase + " WHERE tienda_id = ? ORDER BY dias_hasta_quiebre ASC, clasificacion_abc ASC"
                : sqlBase + " ORDER BY dias_hasta_quiebre ASC, clasificacion_abc ASC";
        List<MetricaReposicion> resultados = new ArrayList<>();

        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            if (tiendaIdFiltro != null) sentencia.setInt(1, tiendaIdFiltro);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) resultados.add(mapearMetrica(resultado));
            }
            return resultados;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar métricas de reposición: " + e.getMessage(), e);
        }
    }

    public Optional<MetricaReposicion> obtenerMetrica(int tiendaId, String familia) {
        String sql = """
            SELECT id, tienda_id, tienda_nombre, familia, clasificacion_abc,
                   stock_actual_estimado, stock_minimo_dinamico, punto_reorden,
                   cantidad_reponer, dias_hasta_quiebre, venta_perdida_total,
                   diagnostico_rotacion, accion_sugerida, ocultar_en_online
            FROM metricas_reposicion
            WHERE tienda_id = ? AND familia = ?
            """;
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, tiendaId);
            sentencia.setString(2, familia);
            try (ResultSet resultado = sentencia.executeQuery()) {
                if (resultado.next()) return Optional.of(mapearMetrica(resultado));
            }
            return Optional.empty();
        } catch (SQLException e) {
            throw new RuntimeException("Error al obtener métrica (" + tiendaId + ", " + familia + "): " + e.getMessage(), e);
        }
    }

    public List<PuntoPrediccion> obtenerSerieTemporal(int tiendaId, String familia) {
        String sql = """
            SELECT fecha, tipo_dato, venta_real, prediccion_prophet,
                   limite_inferior, limite_superior, prediccion_baseline,
                   mape_prophet, mape_baseline
            FROM predicciones_demanda
            WHERE tienda_id = ? AND familia = ?
            ORDER BY fecha ASC
            """;
        List<PuntoPrediccion> serie = new ArrayList<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, tiendaId);
            sentencia.setString(2, familia);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    serie.add(new PuntoPrediccion(
                            resultado.getDate("fecha").toLocalDate(),
                            resultado.getString("tipo_dato"),
                            resultado.getBigDecimal("venta_real"),
                            resultado.getBigDecimal("prediccion_prophet"),
                            resultado.getBigDecimal("limite_inferior"),
                            resultado.getBigDecimal("limite_superior"),
                            resultado.getBigDecimal("prediccion_baseline"),
                            resultado.getBigDecimal("mape_prophet"),
                            resultado.getBigDecimal("mape_baseline")
                    ));
                }
            }
            return serie;
        } catch (SQLException e) {
            throw new RuntimeException("Error al obtener serie temporal (" + tiendaId + ", " + familia + "): " + e.getMessage(), e);
        }
    }

    public Map<String, BigDecimal> obtenerStockActivoPorCategoria() {
        String sql = """
            SELECT UPPER(TRIM(c.nombre)) AS familia, SUM(p.stock) AS stock_real
            FROM producto p
            INNER JOIN categoria c ON c.id_categoria = p.id_categoria
            WHERE p.activo = true
            GROUP BY UPPER(TRIM(c.nombre))
            """;
        Map<String, BigDecimal> stockPorFamilia = new HashMap<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                stockPorFamilia.put(resultado.getString("familia"), resultado.getBigDecimal("stock_real"));
            }
            return stockPorFamilia;
        } catch (SQLException e) {
            throw new RuntimeException("Error al consultar stock real por categoría: " + e.getMessage(), e);
        }
    }

    public Map<String, BigDecimal> obtenerDemandaDiariaPronosticada(Integer tiendaIdFiltro) {
        String sql = """
            SELECT tienda_id, UPPER(TRIM(familia)) AS familia,
                   AVG(prediccion_prophet) AS demanda_diaria
            FROM predicciones_demanda
            WHERE tipo_dato = 'PRONOSTICO' AND prediccion_prophet IS NOT NULL
            """ + (tiendaIdFiltro != null ? " AND tienda_id = ? " : "")
                + "GROUP BY tienda_id, UPPER(TRIM(familia))";
        Map<String, BigDecimal> demandas = new HashMap<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            if (tiendaIdFiltro != null) sentencia.setInt(1, tiendaIdFiltro);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    demandas.put(claveTiendaFamilia(resultado.getInt("tienda_id"), resultado.getString("familia")),
                            resultado.getBigDecimal("demanda_diaria"));
                }
            }
            return demandas;
        } catch (SQLException e) {
            throw new RuntimeException("Error al calcular demanda diaria pronosticada: " + e.getMessage(), e);
        }
    }

    public Map<String, Map<LocalDate, BigDecimal>> obtenerVentasRealesDiarias(LocalDate desde, LocalDate hasta) {
        String sql = """
            SELECT UPPER(TRIM(c.nombre)) AS familia,
                   (v.fecha AT TIME ZONE 'America/Santiago')::date AS fecha,
                   SUM(dv.cantidad) AS unidades_vendidas
            FROM venta v
            INNER JOIN detalle_venta dv ON dv.id_venta = v.id_venta
            INNER JOIN producto p ON p.id_producto = dv.id_producto
            INNER JOIN categoria c ON c.id_categoria = p.id_categoria
            WHERE (v.fecha AT TIME ZONE 'America/Santiago')::date >= ?
              AND (v.fecha AT TIME ZONE 'America/Santiago')::date < ?
              AND (v.fecha AT TIME ZONE 'America/Santiago')::date
                    < (CURRENT_TIMESTAMP AT TIME ZONE 'America/Santiago')::date
            GROUP BY UPPER(TRIM(c.nombre)),
                     (v.fecha AT TIME ZONE 'America/Santiago')::date
            ORDER BY fecha
            """;
        Map<String, Map<LocalDate, BigDecimal>> ventas = new HashMap<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setObject(1, desde);
            sentencia.setObject(2, hasta.plusDays(1));
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    String familia = resultado.getString("familia");
                    LocalDate fecha = resultado.getDate("fecha").toLocalDate();
                    ventas.computeIfAbsent(familia, clave -> new HashMap<>())
                            .put(fecha, resultado.getBigDecimal("unidades_vendidas"));
                }
            }
            return ventas;
        } catch (SQLException e) {
            throw new RuntimeException("Error al consultar ventas reales por categoría y día: " + e.getMessage(), e);
        }
    }

    private String claveTiendaFamilia(int tiendaId, String familia) {
        return tiendaId + "::" + familia;
    }

    private MetricaReposicion mapearMetrica(ResultSet rs) throws SQLException {
        return new MetricaReposicion(
                rs.getInt("id"),
                rs.getInt("tienda_id"),
                rs.getString("tienda_nombre"),
                rs.getString("familia"),
                rs.getString("clasificacion_abc"),
                rs.getBigDecimal("stock_actual_estimado"),
                rs.getBigDecimal("stock_minimo_dinamico"),
                rs.getBigDecimal("punto_reorden"),
                rs.getBigDecimal("cantidad_reponer"),
                rs.getBigDecimal("dias_hasta_quiebre"),
                rs.getBigDecimal("venta_perdida_total"),
                rs.getString("diagnostico_rotacion"),
                rs.getString("accion_sugerida"),
                rs.getBoolean("ocultar_en_online")
        );
    }
}
