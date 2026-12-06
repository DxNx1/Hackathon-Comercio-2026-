package conexion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

public class ConexionBD {
    private static final Map<String, String> ENV_FILE = cargarArchivoEnv();

    private static final String URL = obtenerVariable("DB_URL");
    private static final String USUARIO = obtenerVariable("DB_USER");
    private static final String CONTRASENA = obtenerVariable("DB_PASSWORD");

    public static Connection conectar() {
        if (URL == null || USUARIO == null || CONTRASENA == null) {
            throw new IllegalStateException(
                    "Faltan credenciales. Configura las variables de entorno o crea el archivo .env en la raíz.");
        }
        try {
            return DriverManager.getConnection(URL, USUARIO, CONTRASENA);
        } catch (SQLException e) {
            throw new RuntimeException("Error de conexión a Supabase: " + e.getMessage(), e);
        }
    }

    private static String obtenerVariable(String clave) {
        String valorSistema = System.getenv(clave);
        return (valorSistema != null && !valorSistema.isBlank()) ? valorSistema : ENV_FILE.get(clave);
    }

    private static Map<String, String> cargarArchivoEnv() {
        Map<String, String> vars = new HashMap<>();
        Path rutaEnv = Path.of(".env");
        if (!Files.exists(rutaEnv)) {
            return vars;
        }
        try {
            for (String linea : Files.readAllLines(rutaEnv)) {
                String limpia = linea.trim();
                if (limpia.isEmpty() || limpia.startsWith("#") || !limpia.contains("=")) {
                    continue;
                }
                int idx = limpia.indexOf('=');
                vars.put(limpia.substring(0, idx).trim(), limpia.substring(idx + 1).trim());
            }
        } catch (Exception e) {
            System.out.println("No se pudo leer el archivo .env: " + e.getMessage());
        }
        return vars;
    }
}