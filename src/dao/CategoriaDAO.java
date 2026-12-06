package dao;

import conexion.ConexionBD;
import modelo.Categoria;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;

public class CategoriaDAO {

    public ArrayList<Categoria> listar() {
        ArrayList<Categoria> lista = new ArrayList<>();
        String sql = "SELECT * FROM categoria WHERE activo = true ORDER BY nombre";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                Categoria categoria = new Categoria();
                categoria.setIdCategoria(resultado.getInt("id_categoria"));
                categoria.setNombre(resultado.getString("nombre"));
                categoria.setActivo(resultado.getBoolean("activo"));
                lista.add(categoria);
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar categorías: " + e.getMessage(), e);
        }
    }

    public boolean insertar(String nombre) {
        String sql = "INSERT INTO categoria (nombre, activo) VALUES (?, true)";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setString(1, nombre);
            return sentencia.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("Error al insertar categoría: " + e.getMessage(), e);
        }
    }
}
