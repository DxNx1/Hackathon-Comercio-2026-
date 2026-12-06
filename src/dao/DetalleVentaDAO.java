package dao;

import conexion.ConexionBD;
import modelo.DetalleVenta;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;

public class DetalleVentaDAO {

    public ArrayList<DetalleVenta> listarPorVenta(int idVenta) {
        ArrayList<DetalleVenta> lista = new ArrayList<>();
        String sql = "SELECT dv.id_detalle_venta, dv.id_venta, dv.id_producto, p.nombre AS nombre_producto, "
                + "dv.cantidad, dv.precio_unitario, dv.subtotal FROM detalle_venta dv "
                + "INNER JOIN producto p ON dv.id_producto = p.id_producto "
                + "WHERE dv.id_venta = ? ORDER BY dv.id_detalle_venta";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, idVenta);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    DetalleVenta detalle = new DetalleVenta();
                    detalle.setIdDetalleVenta(resultado.getInt("id_detalle_venta"));
                    detalle.setIdVenta(resultado.getInt("id_venta"));
                    detalle.setIdProducto(resultado.getInt("id_producto"));
                    detalle.setNombreProducto(resultado.getString("nombre_producto"));
                    detalle.setCantidad(resultado.getInt("cantidad"));
                    detalle.setPrecioUnitario(resultado.getDouble("precio_unitario"));
                    detalle.setSubtotal(resultado.getDouble("subtotal"));
                    lista.add(detalle);
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar detalles de venta " + idVenta + ": " + e.getMessage(), e);
        }
    }
}
