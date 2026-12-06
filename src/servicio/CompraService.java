package servicio;

import conexion.ConexionBD;
import modelo.DetalleCompra;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Locale;

public class CompraService {

    public int realizarCompra(int idUsuario, ArrayList<DetalleCompra> detalles, String proveedorFactura) {
        if (idUsuario <= 0 || detalles == null || detalles.isEmpty()) {
            throw new IllegalArgumentException("La compra debe incluir un usuario y al menos un producto");
        }
        for (DetalleCompra detalle : detalles) {
            if (detalle == null || detalle.getIdProducto() <= 0 || detalle.getCantidad() <= 0
                    || !Double.isFinite(detalle.getPrecioCompra()) || detalle.getPrecioCompra() < 0) {
                throw new IllegalArgumentException("Revisa los productos, cantidades y costos de la compra");
            }
        }
        String proveedor = proveedorFactura == null ? "" : proveedorFactura.trim();

        try (Connection conexion = ConexionBD.conectar()) {
            conexion.setAutoCommit(false);
            try {
                double total = 0;
                String sqlBloquearProducto = "SELECT id_producto FROM producto "
                        + "WHERE id_producto = ? AND activo = true FOR UPDATE";
                try (PreparedStatement sentencia = conexion.prepareStatement(sqlBloquearProducto)) {
                    for (DetalleCompra detalle : detalles) {
                        sentencia.setInt(1, detalle.getIdProducto());
                        try (ResultSet resultado = sentencia.executeQuery()) {
                            if (!resultado.next()) {
                                throw new IllegalArgumentException(
                                        "No se encontró un producto activo con ID " + detalle.getIdProducto());
                            }
                        }
                        double subtotal = detalle.getPrecioCompra() * detalle.getCantidad();
                        if (!Double.isFinite(subtotal)) {
                            throw new IllegalArgumentException("El subtotal de la compra excede el valor permitido");
                        }
                        detalle.setSubtotal(subtotal);
                        total += subtotal;
                        if (!Double.isFinite(total)) {
                            throw new IllegalArgumentException("El total de la compra excede el valor permitido");
                        }
                    }
                }

                String responsable = obtenerNombreResponsable(conexion, idUsuario);
                int idCompra = crearCompra(conexion, total, idUsuario);
                if (idCompra <= 0) {
                    throw new SQLException("No se pudo crear el registro de compra");
                }

                String referencia = crearReferencia(idCompra, proveedor,
                        detalles.stream().mapToLong(DetalleCompra::getCantidad).sum(), responsable);
                String sqlDetalle = "INSERT INTO detalle_compra "
                        + "(id_compra, id_producto, cantidad, precio_compra, subtotal) VALUES (?, ?, ?, ?, ?)";
                String sqlActualizarProducto = "UPDATE producto SET stock = stock + ?, precio_compra = ? "
                        + "WHERE id_producto = ?";
                String sqlMovimiento = "INSERT INTO movimiento_inventario "
                        + "(id_producto, tipo, cantidad, referencia) VALUES (?, 'ENTRADA', ?, ?)";

                try (PreparedStatement sentenciaDetalle = conexion.prepareStatement(sqlDetalle);
                     PreparedStatement sentenciaStock = conexion.prepareStatement(sqlActualizarProducto);
                     PreparedStatement sentenciaMovimiento = conexion.prepareStatement(sqlMovimiento)) {
                    for (DetalleCompra detalle : detalles) {
                        sentenciaDetalle.setInt(1, idCompra);
                        sentenciaDetalle.setInt(2, detalle.getIdProducto());
                        sentenciaDetalle.setInt(3, detalle.getCantidad());
                        sentenciaDetalle.setDouble(4, detalle.getPrecioCompra());
                        sentenciaDetalle.setDouble(5, detalle.getSubtotal());
                        sentenciaDetalle.executeUpdate();

                        sentenciaStock.setInt(1, detalle.getCantidad());
                        sentenciaStock.setDouble(2, detalle.getPrecioCompra());
                        sentenciaStock.setInt(3, detalle.getIdProducto());
                        if (sentenciaStock.executeUpdate() == 0) {
                            throw new SQLException("No se pudo actualizar el stock del producto "
                                    + detalle.getIdProducto());
                        }

                        sentenciaMovimiento.setInt(1, detalle.getIdProducto());
                        sentenciaMovimiento.setInt(2, detalle.getCantidad());
                        sentenciaMovimiento.setString(3, referencia);
                        sentenciaMovimiento.executeUpdate();
                    }
                }

                conexion.commit();
                return idCompra;
            } catch (SQLException | RuntimeException e) {
                try {
                    conexion.rollback();
                } catch (SQLException errorRollback) {
                    e.addSuppressed(errorRollback);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al realizar la compra: " + e.getMessage(), e);
        }
    }

    private int crearCompra(Connection conexion, double total, int idUsuario) throws SQLException {
        String sql = "INSERT INTO compra (total, id_usuario) VALUES (?, ?) RETURNING id_compra";
        try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setDouble(1, total);
            sentencia.setInt(2, idUsuario);
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() ? resultado.getInt("id_compra") : 0;
            }
        }
    }

    private String obtenerNombreResponsable(Connection conexion, int idUsuario) throws SQLException {
        String sql = "SELECT nombre FROM usuario WHERE id_usuario = ?";
        try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, idUsuario);
            try (ResultSet resultado = sentencia.executeQuery()) {
                if (!resultado.next()) {
                    throw new IllegalArgumentException("No se encontró el usuario que registra la compra");
                }
                String nombre = resultado.getString("nombre").trim();
                String[] partes = nombre.split("\\s+");
                if (partes.length < 2) {
                    return nombre;
                }
                String inicial = partes[partes.length - 1].substring(0, 1).toUpperCase(Locale.ROOT);
                return partes[0] + " " + inicial + ".";
            }
        }
    }

    private String crearReferencia(int idCompra, String proveedor, long unidades, String responsable) {
        String inicio = "Compra #" + idCompra + " · ";
        String unidadesYResponsable = unidades + " unid. (" + responsable + ")";
        String referencia = inicio + unidadesYResponsable;
        if (!proveedor.isEmpty()) {
            String sufijo = " · " + unidadesYResponsable;
            int espacioProveedor = 90 - inicio.length() - sufijo.length();
            if (espacioProveedor > 0) {
                String proveedorCorto = proveedor.length() > espacioProveedor
                        ? proveedor.substring(0, espacioProveedor).stripTrailing()
                        : proveedor;
                referencia = inicio + proveedorCorto + sufijo;
            }
        }
        return referencia.length() > 90 ? referencia.substring(0, 90) : referencia;
    }
}
