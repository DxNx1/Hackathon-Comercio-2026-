package dao;

import conexion.ConexionBD;
import modelo.DetalleVenta;
import modelo.PagoVenta;
import modelo.Venta;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;

public class VentaDAO {

    public int crearVenta(Venta venta, ArrayList<DetalleVenta> detalles) {
        ArrayList<PagoVenta> pagos = new ArrayList<>();
        pagos.add(new PagoVenta("Efectivo", venta.getTotal(), 0));
        if (venta.getMetodoPago() == null) {
            venta.setMetodoPago("Efectivo");
        }
        try (Connection conexion = ConexionBD.conectar()) {
            conexion.setAutoCommit(false);
            try {
                int idVenta = crearVenta(conexion, venta, detalles, pagos);
                conexion.commit();
                return idVenta;
            } catch (SQLException | RuntimeException e) {
                try {
                    conexion.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                if (e instanceof SQLException errorSql) {
                    throw new RuntimeException("Error al crear la venta y sus detalles: " + errorSql.getMessage(), errorSql);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al crear la venta: " + e.getMessage(), e);
        }
    }

    public int crearVenta(Connection conexion, Venta venta, ArrayList<DetalleVenta> detalles,
                          ArrayList<PagoVenta> pagos) throws SQLException {
        String sqlVenta = "INSERT INTO venta (total, id_usuario, metodo_pago) VALUES (?, ?, ?)";
        String sqlDetalle = "INSERT INTO detalle_venta "
                + "(id_venta, id_producto, cantidad, precio_unitario, subtotal) VALUES (?, ?, ?, ?, ?)";
        String sqlPago = "INSERT INTO pago_venta (id_venta, metodo_pago, monto, vuelto) VALUES (?, ?, ?, ?)";

        int idVenta;
        try (PreparedStatement sentenciaVenta =
                     conexion.prepareStatement(sqlVenta, Statement.RETURN_GENERATED_KEYS)) {
            sentenciaVenta.setDouble(1, venta.getTotal());
            sentenciaVenta.setInt(2, venta.getIdUsuario());
            sentenciaVenta.setString(3, venta.getMetodoPago());
            sentenciaVenta.executeUpdate();
            try (ResultSet claves = sentenciaVenta.getGeneratedKeys()) {
                if (!claves.next()) {
                    throw new SQLException("No se obtuvo el identificador de la venta");
                }
                idVenta = claves.getInt(1);
            }
        }

        try (PreparedStatement sentenciaDetalle = conexion.prepareStatement(sqlDetalle)) {
            for (DetalleVenta detalle : detalles) {
                sentenciaDetalle.setInt(1, idVenta);
                sentenciaDetalle.setInt(2, detalle.getIdProducto());
                sentenciaDetalle.setInt(3, detalle.getCantidad());
                sentenciaDetalle.setDouble(4, detalle.getPrecioUnitario());
                sentenciaDetalle.setDouble(5, detalle.getSubtotal());
                sentenciaDetalle.addBatch();
            }
            sentenciaDetalle.executeBatch();
        }

        try (PreparedStatement sentenciaPago = conexion.prepareStatement(sqlPago)) {
            for (PagoVenta pago : pagos) {
                sentenciaPago.setInt(1, idVenta);
                sentenciaPago.setString(2, pago.getMetodoPago());
                sentenciaPago.setDouble(3, pago.getMonto());
                sentenciaPago.setDouble(4, pago.getVuelto());
                sentenciaPago.addBatch();
            }
            sentenciaPago.executeBatch();
        }
        return idVenta;
    }
}
