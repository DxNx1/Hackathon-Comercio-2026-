package servicio;
import conexion.ConexionBD;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

public class InventarioService {

    public boolean aumentarStock(int idProducto, int cantidad, String referencia) {
        if (cantidad <= 0) {
            return false;
        }
        Connection conexion = null;
        try {
            conexion = ConexionBD.conectar();
            conexion.setAutoCommit(false);
            String sqlStock = "UPDATE producto " + "SET stock = stock + ? " + "WHERE id_producto = ? " + "AND activo = true";
            PreparedStatement sentenciaStock = conexion.prepareStatement(sqlStock);
            sentenciaStock.setInt(1, cantidad);
            sentenciaStock.setInt(2, idProducto);
            int filas = sentenciaStock.executeUpdate();
            if (filas == 0) {
                conexion.rollback();
                return false;
            }
            String sqlMovimiento = "INSERT INTO movimiento_inventario " + "(id_producto, tipo, cantidad, referencia) " + "VALUES (?, 'ENTRADA', ?, ?)";
            PreparedStatement sentenciaMovimiento = conexion.prepareStatement(sqlMovimiento);
            sentenciaMovimiento.setInt(1, idProducto);
            sentenciaMovimiento.setInt(2, cantidad);
            sentenciaMovimiento.setString(3, referencia);
            sentenciaMovimiento.executeUpdate();
            conexion.commit();
            return true;
        } catch (Exception e) {
            try {
                if (conexion != null) {
                    conexion.rollback();
                }
            } catch (Exception error) {
                System.out.println(error.getMessage());
            }
            System.out.println("Error entrada: " + e.getMessage());
            return false;
        }
    }


    public boolean disminuirStock(int idProducto, int cantidad, String referencia) {
        if (cantidad <= 0) {
            return false;
        }
        Connection conexion = null;
        try {
            conexion = ConexionBD.conectar();
            conexion.setAutoCommit(false);
            String sqlBuscar = "SELECT stock " + "FROM producto " + "WHERE id_producto = ? " + "AND activo = true " + "FOR UPDATE";
            PreparedStatement buscar = conexion.prepareStatement(sqlBuscar);
            buscar.setInt(1, idProducto);
            ResultSet resultado = buscar.executeQuery();
            if (!resultado.next()) {
                conexion.rollback();
                return false;
            }
            int stockActual = resultado.getInt("stock");
            if (stockActual < cantidad) {
                conexion.rollback();
                return false;
            }
            String sqlStock = "UPDATE producto " + "SET stock = stock - ? " + "WHERE id_producto = ?";
            PreparedStatement actualizar = conexion.prepareStatement(sqlStock);

            actualizar.setInt(1, cantidad);
            actualizar.setInt(2, idProducto);
            actualizar.executeUpdate();

            String sqlMovimiento = "INSERT INTO movimiento_inventario " + "(id_producto, tipo, cantidad, referencia) " + "VALUES (?, 'SALIDA', ?, ?)";
            PreparedStatement movimiento = conexion.prepareStatement(sqlMovimiento);

            movimiento.setInt(1, idProducto);
            movimiento.setInt(2, cantidad);
            movimiento.setString(3, referencia);
            movimiento.executeUpdate();
            conexion.commit();
            return true;
        } catch (Exception e) {
            try {
                if (conexion != null) {
                    conexion.rollback();
                }
            } catch (Exception error) {
                System.out.println(error.getMessage());
            }
            System.out.println("Error salida: " + e.getMessage());
            return false;
        }
    }
}