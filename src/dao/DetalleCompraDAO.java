package dao;

import conexion.ConexionBD;
import modelo.DetalleCompra;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;

public class DetalleCompraDAO {

    public ArrayList<DetalleCompra> listarPorCompra(int idCompra) {
        ArrayList<DetalleCompra> lista = new ArrayList<>();
        String sql = "SELECT dc.id_detalle_compra, dc.id_compra, dc.id_producto, p.nombre AS nombre_producto, "
                + "dc.cantidad, dc.precio_compra, dc.subtotal FROM detalle_compra dc "
                + "INNER JOIN producto p ON dc.id_producto = p.id_producto "
                + "WHERE dc.id_compra = ? ORDER BY dc.id_detalle_compra";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, idCompra);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    DetalleCompra detalle = new DetalleCompra();
                    detalle.setIdDetalleCompra(resultado.getInt("id_detalle_compra"));
                    detalle.setIdCompra(resultado.getInt("id_compra"));
                    detalle.setIdProducto(resultado.getInt("id_producto"));
                    detalle.setNombreProducto(resultado.getString("nombre_producto"));
                    detalle.setCantidad(resultado.getInt("cantidad"));
                    detalle.setPrecioCompra(resultado.getDouble("precio_compra"));
                    detalle.setSubtotal(resultado.getDouble("subtotal"));
                    lista.add(detalle);
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar detalles de compra " + idCompra + ": " + e.getMessage(), e);
        }
    }
}
