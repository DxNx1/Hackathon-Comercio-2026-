package dao;

import conexion.ConexionBD;
import modelo.MovimientoInventario;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;

public class MovimientoInventarioDAO {

    public ArrayList<MovimientoInventario> listar() {
        ArrayList<MovimientoInventario> lista = new ArrayList<>();
        String sql = "SELECT m.id_movimiento, m.id_producto, p.nombre AS nombre_producto, "
                + "p.codigo AS codigo_producto, m.tipo, m.cantidad, m.fecha, m.referencia "
                + "FROM movimiento_inventario m INNER JOIN producto p ON m.id_producto = p.id_producto "
                + "ORDER BY m.fecha DESC";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                lista.add(convertirMovimiento(resultado));
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar movimientos de inventario: " + e.getMessage(), e);
        }
    }

    public ArrayList<MovimientoInventario> listarPorFecha(LocalDateTime fechaInicio, LocalDateTime fechaFin) {
        ArrayList<MovimientoInventario> lista = new ArrayList<>();
        String sql = "SELECT m.id_movimiento, m.id_producto, p.nombre AS nombre_producto, "
                + "p.codigo AS codigo_producto, m.tipo, m.cantidad, m.fecha, m.referencia "
                + "FROM movimiento_inventario m INNER JOIN producto p ON m.id_producto = p.id_producto "
                + "WHERE m.fecha >= ? AND m.fecha < ? ORDER BY m.fecha DESC";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, Timestamp.valueOf(fechaInicio));
            sentencia.setTimestamp(2, Timestamp.valueOf(fechaFin));
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    lista.add(convertirMovimiento(resultado));
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar movimientos entre " + fechaInicio + " y " + fechaFin
                    + ": " + e.getMessage(), e);
        }
    }

    private MovimientoInventario convertirMovimiento(ResultSet resultado) throws SQLException {
        MovimientoInventario movimiento = new MovimientoInventario();
        movimiento.setIdMovimiento(resultado.getInt("id_movimiento"));
        movimiento.setIdProducto(resultado.getInt("id_producto"));
        movimiento.setNombreProducto(resultado.getString("nombre_producto"));
        movimiento.setCodigoProducto(resultado.getString("codigo_producto"));
        movimiento.setTipo(resultado.getString("tipo"));
        movimiento.setCantidad(resultado.getInt("cantidad"));
        movimiento.setFecha(resultado.getTimestamp("fecha").toLocalDateTime());
        movimiento.setReferencia(resultado.getString("referencia"));
        return movimiento;
    }
}
