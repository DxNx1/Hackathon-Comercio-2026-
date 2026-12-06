package dao;

import conexion.ConexionBD;
import modelo.PagoVenta;
import modelo.Venta;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;

public class VentaHistorialDAO {

    public ArrayList<Venta> listarPorFecha(LocalDate fecha) {
        ArrayList<Venta> lista = new ArrayList<>();
        String sql = "SELECT v.id_venta, v.fecha, v.total, v.id_usuario, v.metodo_pago, u.nombre AS nombre_usuario "
                + "FROM venta v INNER JOIN usuario u ON v.id_usuario = u.id_usuario "
                + "WHERE v.fecha >= ? AND v.fecha < ? ORDER BY v.fecha DESC";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, Timestamp.valueOf(fecha.atStartOfDay()));
            sentencia.setTimestamp(2, Timestamp.valueOf(fecha.plusDays(1).atStartOfDay()));
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    Venta venta = new Venta();
                    venta.setIdVenta(resultado.getInt("id_venta"));
                    venta.setFecha(resultado.getTimestamp("fecha").toLocalDateTime());
                    venta.setTotal(resultado.getDouble("total"));
                    venta.setIdUsuario(resultado.getInt("id_usuario"));
                    venta.setNombreUsuario(resultado.getString("nombre_usuario"));
                    venta.setMetodoPago(resultado.getString("metodo_pago"));
                    lista.add(venta);
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar ventas para la fecha " + fecha + ": " + e.getMessage(), e);
        }
    }

    public ArrayList<Venta> listarPorFechaYUsuario(LocalDate fecha, int idUsuario) {
        ArrayList<Venta> lista = new ArrayList<>();
        String sql = "SELECT v.id_venta, v.fecha, v.total, v.id_usuario, v.metodo_pago, u.nombre AS nombre_usuario "
                + "FROM venta v INNER JOIN usuario u ON v.id_usuario = u.id_usuario "
                + "WHERE v.fecha >= ? AND v.fecha < ? AND v.id_usuario = ? ORDER BY v.fecha DESC";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, Timestamp.valueOf(fecha.atStartOfDay()));
            sentencia.setTimestamp(2, Timestamp.valueOf(fecha.plusDays(1).atStartOfDay()));
            sentencia.setInt(3, idUsuario);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    Venta venta = new Venta();
                    venta.setIdVenta(resultado.getInt("id_venta"));
                    venta.setFecha(resultado.getTimestamp("fecha").toLocalDateTime());
                    venta.setTotal(resultado.getDouble("total"));
                    venta.setIdUsuario(resultado.getInt("id_usuario"));
                    venta.setNombreUsuario(resultado.getString("nombre_usuario"));
                    venta.setMetodoPago(resultado.getString("metodo_pago"));
                    lista.add(venta);
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar ventas del usuario " + idUsuario
                    + " para la fecha " + fecha + ": " + e.getMessage(), e);
        }
    }

    public boolean perteneceAUsuario(int idVenta, int idUsuario) {
        String sql = "SELECT 1 FROM venta WHERE id_venta = ? AND id_usuario = ?";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, idVenta);
            sentencia.setInt(2, idUsuario);
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next();
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al comprobar propietario de la venta " + idVenta
                    + ": " + e.getMessage(), e);
        }
    }

    public ArrayList<PagoVenta> listarPagosPorVenta(int idVenta) {
        ArrayList<PagoVenta> lista = new ArrayList<>();
        String sql = "SELECT metodo_pago, monto, vuelto FROM pago_venta WHERE id_venta = ? ORDER BY id_pago";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, idVenta);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    PagoVenta pago = new PagoVenta();
                    pago.setMetodoPago(resultado.getString("metodo_pago"));
                    pago.setMonto(resultado.getDouble("monto"));
                    pago.setVuelto(resultado.getDouble("vuelto"));
                    lista.add(pago);
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar pagos de la venta " + idVenta + ": " + e.getMessage(), e);
        }
    }
}
