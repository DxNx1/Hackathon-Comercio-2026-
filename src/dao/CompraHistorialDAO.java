package dao;

import conexion.ConexionBD;
import modelo.Compra;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;

public class CompraHistorialDAO {

    public ArrayList<Compra> listarComprasPorFecha(LocalDate fecha) {
        ArrayList<Compra> lista = new ArrayList<>();
        String sql = "SELECT c.id_compra, c.fecha, c.total, c.id_usuario, u.nombre AS nombre_usuario "
                + "FROM compra c INNER JOIN usuario u ON c.id_usuario = u.id_usuario "
                + "WHERE c.fecha >= ? AND c.fecha < ? ORDER BY c.fecha DESC";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setTimestamp(1, Timestamp.valueOf(fecha.atStartOfDay()));
            sentencia.setTimestamp(2, Timestamp.valueOf(fecha.plusDays(1).atStartOfDay()));
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    Compra compra = new Compra();
                    compra.setIdCompra(resultado.getInt("id_compra"));
                    compra.setFecha(resultado.getTimestamp("fecha").toLocalDateTime());
                    compra.setTotal(resultado.getDouble("total"));
                    compra.setIdUsuario(resultado.getInt("id_usuario"));
                    compra.setNombreUsuario(resultado.getString("nombre_usuario"));
                    lista.add(compra);
                }
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar compras para la fecha " + fecha + ": " + e.getMessage(), e);
        }
    }
}
