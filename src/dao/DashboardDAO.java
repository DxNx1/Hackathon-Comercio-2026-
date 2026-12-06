package dao;

import conexion.ConexionBD;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

public class DashboardDAO {

    public double ventasHoy() {
        String sql = "SELECT COALESCE(SUM(total), 0) AS total FROM venta WHERE fecha::date = CURRENT_DATE";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            return resultado.next() ? resultado.getDouble("total") : 0;
        } catch (SQLException e) {
            throw new RuntimeException("Error al obtener ventas de hoy: " + e.getMessage(), e);
        }
    }

    public double comprasHoy() {
        String sql = "SELECT COALESCE(SUM(total), 0) AS total FROM compra WHERE fecha::date = CURRENT_DATE";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            return resultado.next() ? resultado.getDouble("total") : 0;
        } catch (SQLException e) {
            throw new RuntimeException("Error al obtener compras de hoy: " + e.getMessage(), e);
        }
    }

    public double ventasPorFecha(LocalDate fecha) {
        String sql = "SELECT COALESCE(SUM(total), 0) AS total FROM venta WHERE fecha >= ? AND fecha < ?";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, java.sql.Timestamp.valueOf(fecha.atStartOfDay()));
            sentencia.setTimestamp(2, java.sql.Timestamp.valueOf(fecha.plusDays(1).atStartOfDay()));
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() ? resultado.getDouble("total") : 0;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al obtener ventas de la fecha " + fecha + ": " + e.getMessage(), e);
        }
    }

    public double comprasPorFecha(LocalDate fecha) {
        String sql = "SELECT COALESCE(SUM(total), 0) AS total FROM compra WHERE fecha >= ? AND fecha < ?";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, java.sql.Timestamp.valueOf(fecha.atStartOfDay()));
            sentencia.setTimestamp(2, java.sql.Timestamp.valueOf(fecha.plusDays(1).atStartOfDay()));
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() ? resultado.getDouble("total") : 0;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al obtener compras de la fecha " + fecha + ": " + e.getMessage(), e);
        }
    }

    public int contarVentasPorFecha(LocalDate fecha) {
        String sql = "SELECT COUNT(*) AS cantidad FROM venta WHERE fecha >= ? AND fecha < ?";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, java.sql.Timestamp.valueOf(fecha.atStartOfDay()));
            sentencia.setTimestamp(2, java.sql.Timestamp.valueOf(fecha.plusDays(1).atStartOfDay()));
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() ? resultado.getInt("cantidad") : 0;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al contar ventas de la fecha " + fecha + ": " + e.getMessage(), e);
        }
    }
}
