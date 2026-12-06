package dao;

import conexion.ConexionBD;
import modelo.Usuario;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class UsuarioDAO {

    public void inicializarEsquema() {
        enTransaccion("inicializar usuarios", conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(
                    "ALTER TABLE usuario ADD COLUMN IF NOT EXISTS activo BOOLEAN NOT NULL DEFAULT TRUE")) {
                sentencia.execute();
            }
            try (PreparedStatement sentencia = conexion.prepareStatement(
                    "UPDATE usuario SET activo = TRUE WHERE activo IS NULL")) {
                sentencia.executeUpdate();
            }
            try (PreparedStatement sentencia = conexion.prepareStatement(
                    "ALTER TABLE usuario ALTER COLUMN activo SET DEFAULT TRUE, "
                            + "ALTER COLUMN activo SET NOT NULL")) {
                sentencia.execute();
            }
            return null;
        });
    }

    public Usuario iniciarSesion(String correo, String contrasena) {
        String sql = "SELECT id_usuario, nombre, correo, rol, activo "
                + "FROM usuario WHERE correo = ? AND contrasena = ? AND activo = TRUE";
        return enTransaccion("iniciar sesión", conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                sentencia.setString(1, correo);
                sentencia.setString(2, hashContrasena(contrasena));
                try (ResultSet consulta = sentencia.executeQuery()) {
                    if (!consulta.next()) {
                        return null;
                    }
                    Usuario usuario = new Usuario();
                    usuario.setIdUsuario(consulta.getInt("id_usuario"));
                    usuario.setNombre(consulta.getString("nombre"));
                    usuario.setCorreo(consulta.getString("correo"));
                    usuario.setRol(consulta.getString("rol"));
                    usuario.setActivo(consulta.getBoolean("activo"));
                    return usuario;
                }
            }
        });
    }

    public boolean esUsuarioActivoConRol(int idUsuario, String rol) {
        String sql = "SELECT 1 FROM usuario WHERE id_usuario = ? AND rol = ? AND activo = TRUE";
        return enTransaccion("validar sesión", conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                sentencia.setInt(1, idUsuario);
                sentencia.setString(2, rol);
                try (ResultSet consulta = sentencia.executeQuery()) {
                    return consulta.next();
                }
            }
        });
    }

    public List<Map<String, Object>> listarUsuarios() {
        String sql = "SELECT id_usuario, nombre, correo, rol, activo "
                + "FROM usuario ORDER BY id_usuario ASC";
        return enTransaccion("listar usuarios", conexion -> {
            List<Map<String, Object>> usuarios = new ArrayList<>();
            try (PreparedStatement sentencia = conexion.prepareStatement(sql);
                 ResultSet consulta = sentencia.executeQuery()) {
                while (consulta.next()) {
                    Map<String, Object> usuario = new LinkedHashMap<>();
                    usuario.put("id", consulta.getInt("id_usuario"));
                    usuario.put("nombre", consulta.getString("nombre"));
                    usuario.put("email", consulta.getString("correo"));
                    usuario.put("rol", consulta.getString("rol"));
                    usuario.put("activo", consulta.getBoolean("activo"));
                    usuarios.add(usuario);
                }
            }
            return usuarios;
        });
    }

    public boolean registrarVendedor(String nombre, String correo, String contrasena) {
        return registrarUsuario(nombre, correo, contrasena, "VENDEDOR");
    }

    public boolean registrarUsuario(String nombre, String correo, String contrasena, String rol) {
        validarContrasena(contrasena);
        String rolValidado = validarRol(rol);
        String sql = "INSERT INTO usuario (nombre, correo, contrasena, rol, activo) VALUES (?, ?, ?, ?, TRUE)";
        return enTransaccion("registrar usuario", conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                sentencia.setString(1, nombre == null ? null : nombre.trim());
                sentencia.setString(2, correo == null ? null : correo.trim());
                sentencia.setString(3, hashContrasena(contrasena));
                sentencia.setString(4, rolValidado);
                return sentencia.executeUpdate() > 0;
            }
        });
    }

    public boolean cambiarRol(int idUsuario, String rol) {
        String rolValidado = validarRol(rol);
        return actualizarUsuario(
                "UPDATE usuario SET rol = ? WHERE id_usuario = ?",
                "actualizar rol de usuario",
                sentencia -> {
                    sentencia.setString(1, rolValidado);
                    sentencia.setInt(2, idUsuario);
                });
    }

    public boolean cambiarEstado(int idUsuario, boolean activo) {
        return actualizarUsuario(
                "UPDATE usuario SET activo = ? WHERE id_usuario = ?",
                "actualizar estado de usuario",
                sentencia -> {
                    sentencia.setBoolean(1, activo);
                    sentencia.setInt(2, idUsuario);
                });
    }

    public boolean actualizarContrasena(int idUsuario, String contrasena) {
        validarContrasena(contrasena);
        return actualizarUsuario(
                "UPDATE usuario SET contrasena = ? WHERE id_usuario = ?",
                "actualizar contraseña de usuario",
                sentencia -> {
                    sentencia.setString(1, hashContrasena(contrasena));
                    sentencia.setInt(2, idUsuario);
                });
    }

    private boolean actualizarUsuario(String sql, String operacion, ConfiguradorSentencia configurador) {
        return enTransaccion(operacion, conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                configurador.configurar(sentencia);
                return sentencia.executeUpdate() > 0;
            }
        });
    }

    private String validarRol(String rol) {
        if (rol == null || (!"ADMIN".equalsIgnoreCase(rol) && !"VENDEDOR".equalsIgnoreCase(rol))) {
            throw new IllegalArgumentException("El rol debe ser ADMIN o VENDEDOR");
        }
        return rol.toUpperCase();
    }

    private void validarContrasena(String contrasena) {
        if (contrasena == null || contrasena.length() < 4) {
            throw new IllegalArgumentException("La contraseña debe tener al menos 4 caracteres");
        }
    }

    private String hashContrasena(String contrasena) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(contrasena.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("El algoritmo SHA-256 no está disponible en esta JVM.", e);
        }
    }

    private <T> T enTransaccion(String operacion, OperacionSQL<T> accion) {
        try (Connection conexion = ConexionBD.conectar()) {
            boolean transaccionIniciada = false;
            RuntimeException fallo = null;
            try {
                conexion.setAutoCommit(false);
                transaccionIniciada = true;
                T resultado = accion.ejecutar(conexion);
                conexion.commit();
                return resultado;
            } catch (SQLException e) {
                if (transaccionIniciada) {
                    try {
                        conexion.rollback();
                    } catch (SQLException errorRollback) {
                        e.addSuppressed(errorRollback);
                    }
                }
                fallo = new RuntimeException("Error al " + operacion + ": " + e.getMessage(), e);
                throw fallo;
            } catch (RuntimeException e) {
                if (transaccionIniciada) {
                    try {
                        conexion.rollback();
                    } catch (SQLException errorRollback) {
                        e.addSuppressed(errorRollback);
                    }
                }
                fallo = e;
                throw e;
            } finally {
                if (transaccionIniciada) {
                    try {
                        conexion.setAutoCommit(true);
                    } catch (SQLException errorRestauracion) {
                        RuntimeException error = new RuntimeException(
                                "Error al restaurar autoCommit tras " + operacion + ": "
                                        + errorRestauracion.getMessage(),
                                errorRestauracion);
                        if (fallo != null) {
                            fallo.addSuppressed(error);
                        } else {
                            throw error;
                        }
                    }
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al " + operacion + ": " + e.getMessage(), e);
        }
    }

    @FunctionalInterface
    private interface OperacionSQL<T> {
        T ejecutar(Connection conexion) throws SQLException;
    }

    @FunctionalInterface
    private interface ConfiguradorSentencia {
        void configurar(PreparedStatement sentencia) throws SQLException;
    }
}
