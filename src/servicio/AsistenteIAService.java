package servicio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import modelo.MetricaReposicion;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class AsistenteIAService {

    private final ObjectMapper mapper;
    private final HttpClient httpClient;

    public AsistenteIAService(ObjectMapper mapper) {
        this.mapper = mapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    public Map<String, Object> responderConsulta(String pregunta, List<MetricaReposicion> metricasContexto) {
        if (metricasContexto == null || metricasContexto.isEmpty()) {
            return Map.of(
                    "origen", "RESPALDO_REGLAS",
                    "respuesta", "No hay métricas cargadas para la tienda o familia seleccionada."
            );
        }

        String apiKey = obtenerEnv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            return Map.of(
                    "origen", "RESPALDO_REGLAS",
                    "respuesta", generarRespaldoDeterminista(pregunta, metricasContexto)
            );
        }

        try {
            String jsonDatos = mapper.writeValueAsString(metricasContexto);
            String promptSistema = """
                Eres el Copiloto Comercial de Cuentas Claras (ERP/POS minorista).
                REGLAS ESTRICTAS:
                1. NUNCA realices cálculos matemáticos, sumas, restas ni estimaciones nuevas.
                2. Usa EXCLUSIVAMENTE los valores numéricos exactos entregados en el JSON de contexto.
                3. Responde en español, de forma ejecutiva, breve (máximo 4 viñetas o 1 párrafo corto) y accionable para el dueño del negocio.
                4. Si oculta en online es true, menciona explícitamente que la venta web está bloqueada para proteger el stock físico.
                """;

            String promptUsuario = "DATOS VALIDADOS (JSON):\n" + jsonDatos + "\n\nPREGUNTA DEL USUARIO:\n" + pregunta;

            Map<String, Object> payload = Map.of(
                    "system_instruction", Map.of("parts", List.of(Map.of("text", promptSistema))),
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", promptUsuario)))),
                    "generationConfig", Map.of("temperature", 0.2, "maxOutputTokens", 350)
            );

            String url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey.trim();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JsonNode root = mapper.readTree(response.body());
                String texto = root.path("candidates").path(0)
                        .path("content").path("parts").path(0)
                        .path("text").asText("");
                if (!texto.isBlank()) {
                    return Map.of(
                            "origen", "LLM_GEMINI",
                            "respuesta", texto.trim()
                    );
                }
            }
        } catch (Exception ignored) {
            // Timeout de 5s o fallo de red -> pasa directo al respaldo determinista sin caer
        }

        return Map.of(
                "origen", "RESPALDO_REGLAS",
                "respuesta", generarRespaldoDeterminista(pregunta, metricasContexto)
        );
    }

    private static String obtenerEnv(String clave) {
        String valor = System.getenv(clave);
        if (valor != null && !valor.isBlank()) return valor.trim();

        for (Path ruta : List.of(Paths.get(".env"), Paths.get("..", ".env"))) {
            if (!Files.isRegularFile(ruta)) continue;
            try {
                for (String linea : Files.readAllLines(ruta, StandardCharsets.UTF_8)) {
                    String contenido = linea.trim();
                    if (contenido.isEmpty() || contenido.startsWith("#")) continue;
                    int separador = contenido.indexOf('=');
                    if (separador < 0 || !contenido.substring(0, separador).trim().equals(clave)) continue;
                    String encontrado = contenido.substring(separador + 1).trim();
                    if (encontrado.length() >= 2) {
                        char primero = encontrado.charAt(0);
                        char ultimo = encontrado.charAt(encontrado.length() - 1);
                        if ((primero == '"' && ultimo == '"') || (primero == '\'' && ultimo == '\'')) {
                            encontrado = encontrado.substring(1, encontrado.length() - 1).trim();
                        }
                    }
                    if (!encontrado.isEmpty()) return encontrado;
                }
            } catch (java.io.IOException e) {
                System.err.println("No se pudo leer " + ruta + ": " + e.getMessage());
            }
        }
        return null;
    }

    private String generarRespaldoDeterminista(String pregunta, List<MetricaReposicion> metricas) {
        MetricaReposicion masUrgente = metricas.stream()
                .min(Comparator.comparing(MetricaReposicion::diasHastaQuiebre))
                .orElse(metricas.get(0));

        long bloqueadosOnline = metricas.stream().filter(MetricaReposicion::ocultarEnOnline).count();

        StringBuilder sb = new StringBuilder();
        sb.append("**Diagnóstico prioritario (Motor de Reglas):**\n");
        sb.append("• **Mayor urgencia:** ").append(masUrgente.familia())
                .append(" en ").append(masUrgente.tiendaNombre())
                .append(" (Clase ").append(masUrgente.clasificacionAbc()).append("). ")
                .append("Stock actual: ").append(masUrgente.stockActualEstimado())
                .append(" u. | Cobertura: ").append(masUrgente.diasHastaQuiebre()).append(" días.\n");
        sb.append("• **Acción sugerida:** ").append(masUrgente.accionSugerida())
                .append(" (Pedir ").append(masUrgente.cantidadReponer()).append(" unidades; ROP: ")
                .append(masUrgente.puntoReorden()).append(").\n");
        sb.append("• **Venta perdida acumulada:** ").append(masUrgente.ventaPerdidaTotal()).append(" unidades.\n");
        if (bloqueadosOnline > 0) {
            sb.append("• **Protección Omnicanal:** ").append(bloqueadosOnline)
                    .append(" categoría(s) bloqueada(s) automáticamente en canal online por stock crítico.");
        }
        return sb.toString();
    }
}