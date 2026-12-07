package main;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import conexion.ConexionBD;
import controlador.*;
import dao.CategoriaDAO;
import dao.UsuarioDAO;
import io.javalin.Javalin;
import io.javalin.json.JavalinJackson;
import modelo.*;
import dao.PrediccionDAO;
import servicio.AsistenteIAService;
import java.util.List;
import java.util.Optional;

import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Map;
import java.util.Comparator;
import java.util.Locale;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.stream.Collectors;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class Main {
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private static final String SYSTEM_INSTRUCTION_GEMINI =
            "Eres el asesor comercial de Cuentas Claras para negocios en Chile. Interpreta exclusivamente el JSON validado y entrega recomendaciones claras y accionables.\n" +
                    "PRIORIDAD MÁXIMA — RECHAZO DE CÁLCULOS: No sumes, restes, multipliques, dividas ni simules escenarios. Si el usuario pide explícitamente multiplicar, sumar, dividir o calcular algo como “x2”, responde PRIMERO: “No realizo cálculos ni simulaciones para evitar errores; el dato validado en el sistema es [valor exacto]”, sustituyendo el marcador por el valor literal pertinente del JSON. Aplica esta regla antes de considerar modo_enfoque. Úsala únicamente ante una solicitud explícita de cálculo o escenario hipotético, nunca en preguntas informativas normales.\n" +
                    "ALCANCE OBLIGATORIO: Lee meta_contexto.modo_enfoque. Si es GLOBAL, responde sobre todo el negocio usando resumen_global_negocio, resumen_por_sucursal y tablero_completo_familias; prioriza categorías Clase A (Alta rotación) críticas con pedido requerido. Si es CATEGORIA, céntrate en foco_categoria_seleccionada y en la fila de esa misma categoría y sucursal dentro de tablero_completo_familias; indica su importancia_abc y distingue sus cifras de los totales globales. Si preguntan por dinero perdido en modo CATEGORIA, menciona primero la perdida_registrada de esa categoría (por ejemplo, “$0 CLP en esta categoría”) y después aclara la perdida_acumulada_total_global de todo el negocio. Sigue también meta_contexto.instruccion_alcance.\n" +
                    "DATOS: Usa exclusivamente la importancia_abc y cifras del JSON. No inventes datos, categorías ni nombres propios de personas. Copia literalmente los formatos numéricos del JSON: unidades con “u.”, dinero como “$... CLP”, coma decimal y punto de miles; porcentajes con %. No cambies ni recalcules formatos.\n" +
                    "6. PROHIBIDO CITAR CLAVES TÉCNICAS DEL JSON: Nunca escribas nombres de campos internos con guiones bajos como \"pedido_sugerido_total_global\" o \"importancia_abc\" en tu respuesta; tradúcelos siempre a lenguaje natural (ej. \"el pedido sugerido total\" o \"clasificada como Clase B\").\n" +
                    "PRIORIDAD COMERCIAL: Respeta primero el estado_reposicion validado. Stock crítico requiere comunicar el quiebre y el pedido sugerido; mercadería de venta lenta (Clase C y duración mayor a 14 días) requiere recomendar promociones y visibilidad web, sin pedido. No conviertas una categoría lenta en compra urgente.\n" +
                    "Habla siempre de tú (puedes decir “socio”), nunca “usted”. Evita jerga técnica, incluidas MAPE, Holt, YoY y SKU; di “precisión del pronóstico” y “variación anual”. Empieza por la acción principal.\n" +
                    "Devuelve exclusivamente JSON válido con exactamente dos claves: {\"decision_web\":\"consejo breve para pantalla\",\"mensaje_whatsapp\":\"el mismo resumen para WhatsApp\"}. Usa máximo 3 viñetas, **negrita** para web y *negrita* para WhatsApp, y hasta 3 emojis sobrios.";

    public static void main(String[] args) {
        // Configurar Jackson para que entienda LocalDateTime (fechas de ventas/compras)
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        Javalin app = Javalin.create(config -> {
            config.jsonMapper(new JavalinJackson(mapper, false));
            // Carpeta donde pondremos index.html (src/main/resources/public o resources/public)
            config.staticFiles.add("/public");
        }).start(8080);

        // Instanciar tus controladores y DAOs existentes
        UsuarioDAO usuarioDAO = new UsuarioDAO();
        usuarioDAO.inicializarEsquema();
        CategoriaDAO categoriaDAO = new CategoriaDAO();
        DashboardController dashboardCtrl = new DashboardController();
        ProductoController productoCtrl = new ProductoController();
        VentaController ventaCtrl = new VentaController();
        CompraController compraCtrl = new CompraController();
        VentaHistorialController ventaHistCtrl = new VentaHistorialController();
        CompraHistorialController compraHistCtrl = new CompraHistorialController();
        DetalleVentaController detVentaCtrl = new DetalleVentaController();
        DetalleCompraController detCompraCtrl = new DetalleCompraController();
        MovimientoInventarioController movCtrl = new MovimientoInventarioController();
        PrediccionDAO prediccionDAO = new PrediccionDAO();
        AsistenteIAService asistenteIA = new AsistenteIAService(mapper);

        // 1. LOGIN Y USUARIOS
        app.post("/api/login", ctx -> {
            LoginRequest body = ctx.bodyAsClass(LoginRequest.class);
            Usuario u = usuarioDAO.iniciarSesion(body.correo, body.contrasena);
            if (u != null) {
                u.setContrasena(null); // No enviar contraseña al navegador
                ctx.json(u);
            } else {
                ctx.status(401).json(Map.of("error", "Credenciales incorrectas"));
            }
        });

        // 2. DASHBOARD
        app.get("/api/dashboard", ctx -> {
            LocalDate fecha;
            try {
                String fechaParam = ctx.queryParam("fecha");
                fecha = fechaParam == null || fechaParam.isBlank() ? LocalDate.now() : LocalDate.parse(fechaParam);
            } catch (DateTimeParseException e) {
                ctx.status(400).json(Map.of("error", "La fecha debe tener formato YYYY-MM-DD"));
                return;
            }
            double ventas = dashboardCtrl.ventasPorFecha(fecha);
            double compras = dashboardCtrl.comprasPorFecha(fecha);
            ctx.json(Map.of(
                    "fecha", fecha.toString(),
                    "totalProductos", dashboardCtrl.contarProductos(),
                    "stockBajo", dashboardCtrl.contarStockBajo(),
                    "ventasHoy", ventas,
                    "comprasHoy", compras,
                    "cantidadVentas", dashboardCtrl.contarVentasPorFecha(fecha),
                    "balanceNeto", ventas - compras
            ));
        });

        // 3. CATEGORIAS
        app.get("/api/categorias", ctx -> ctx.json(categoriaDAO.listar()));
        app.post("/api/categorias", ctx -> {
            CategoriaRequest body = ctx.bodyAsClass(CategoriaRequest.class);
            boolean ok = categoriaDAO.insertar(body.nombre);
            ctx.json(Map.of("ok", ok));
        });

        // 4. PRODUCTOS E INVENTARIO
        app.get("/api/productos", ctx -> {
            boolean incluirInactivos = "ADMIN".equalsIgnoreCase(ctx.header("X-User-Role"))
                    && "true".equalsIgnoreCase(ctx.queryParam("incluirInactivos"));
            ctx.json(productoCtrl.listarProductos(incluirInactivos));
        });
        app.get("/api/productos/mas-vendidos", ctx -> ctx.json(productoCtrl.listarMasVendidos()));
        app.get("/api/productos/stock-bajo", ctx -> ctx.json(productoCtrl.productosStockBajo()));

        app.post("/api/productos", ctx -> {
            Producto p = ctx.bodyAsClass(Producto.class);
            boolean ok = productoCtrl.insertarProducto(p);
            ctx.json(Map.of("ok", ok));
        });

        app.put("/api/productos/{id}", ctx -> {
            Producto p = ctx.bodyAsClass(Producto.class);
            int id = Integer.parseInt(ctx.pathParam("id"));
            if (p == null || p.getCodigo() == null || p.getCodigo().isBlank()
                    || p.getNombre() == null || p.getNombre().isBlank()
                    || p.getCategoria() == null || p.getCategoria().getIdCategoria() <= 0
                    || !Double.isFinite(p.getPrecioCompra()) || !Double.isFinite(p.getPrecioVenta())
                    || p.getPrecioCompra() < 0 || p.getPrecioVenta() < 0 || p.getStockMinimo() < 0) {
                ctx.status(400).json(Map.of("ok", false, "error", "Datos de producto inválidos"));
                return;
            }
            if (productoCtrl.existeCodigo(p.getCodigo().trim(), id)) {
                ctx.status(409).json(Map.of("ok", false, "error", "El código SKU ya está asignado a otro producto"));
                return;
            }
            p.setCodigo(p.getCodigo().trim());
            p.setNombre(p.getNombre().trim());
            p.setIdProducto(id);
            if (!productoCtrl.actualizarFichaProducto(p)) {
                ctx.status(404).json(Map.of("ok", false, "error", "Producto no encontrado"));
                return;
            }
            ctx.json(productoCtrl.buscarPorId(id));
        });

        app.put("/api/productos/{id}/estado", ctx -> {
            EstadoProductoRequest body = ctx.bodyAsClass(EstadoProductoRequest.class);
            if (body == null || body.activo == null) {
                ctx.status(400).json(Map.of("ok", false, "error", "El campo activo es obligatorio"));
                return;
            }
            int id = Integer.parseInt(ctx.pathParam("id"));
            if (!productoCtrl.cambiarEstadoProducto(id, body.activo)) {
                ctx.status(404).json(Map.of("ok", false, "error", "Producto no encontrado"));
                return;
            }
            ctx.json(Map.of("ok", true));
        });

        app.delete("/api/productos/{id}", ctx -> {
            int id = Integer.parseInt(ctx.pathParam("id"));
            ctx.json(Map.of("ok", productoCtrl.desactivarProducto(id)));
        });

        app.post("/api/inventario/ajustar", ctx -> {
            AjusteInventarioRequest body = ctx.bodyAsClass(AjusteInventarioRequest.class);
            ctx.json(Map.of("ok", productoCtrl.ajustarInventario(
                    body.idProducto, body.diferencia, body.referencia)));
        });

        // 5. VENTAS (POS)
        app.post("/api/ventas", ctx -> {
            VentaRequest req = ctx.bodyAsClass(VentaRequest.class);
            int idUsuarioSesion = Integer.parseInt(ctx.header("X-User-Id"));
            if (req == null || (!"ADMIN".equalsIgnoreCase(ctx.header("X-User-Role"))
                    && req.idUsuario != idUsuarioSesion)) {
                ctx.status(403).json(Map.of("ok", false, "error", "No puedes registrar ventas en nombre de otro usuario"));
                return;
            }
            try {
                int idVenta = ventaCtrl.realizarVenta(req.idUsuario, req.detalles, req.pagos);
                if (idVenta > 0) {
                    ctx.json(Map.of("ok", true, "idVenta", idVenta));
                } else {
                    ctx.status(400).json(Map.of("ok", false, "error", "Stock insuficiente para completar la venta"));
                }
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("ok", false, "error", e.getMessage()));
            }
        });

        // 6. COMPRAS A PROVEEDORES
        app.post("/api/compras", ctx -> {
            CompraRequest req = ctx.bodyAsClass(CompraRequest.class);
            try {
                int idCompra = compraCtrl.realizarCompra(req.idUsuario, req.detalles, req.proveedorFactura);
                ctx.json(Map.of("ok", true, "idCompra", idCompra));
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("ok", false, "error", e.getMessage()));
            }
        });

        // 7. HISTORIALES Y KARDEX (MOVIMIENTOS)
        app.get("/api/historial/ventas", ctx -> {
            String fechaStr = ctx.queryParam("fecha");
            LocalDate fecha = (fechaStr != null && !fechaStr.isEmpty()) ? LocalDate.parse(fechaStr) : LocalDate.now();
            if ("ADMIN".equalsIgnoreCase(ctx.header("X-User-Role"))) {
                ctx.json(ventaHistCtrl.listarVentasPorFecha(fecha));
            } else {
                int idUsuario = Integer.parseInt(ctx.header("X-User-Id"));
                ctx.json(ventaHistCtrl.listarVentasPorFechaYUsuario(fecha, idUsuario));
            }
        });
        app.get("/api/historial/ventas/{id}", ctx -> {
            int id = Integer.parseInt(ctx.pathParam("id"));
            if (!"ADMIN".equalsIgnoreCase(ctx.header("X-User-Role"))
                    && !ventaHistCtrl.perteneceAUsuario(id, Integer.parseInt(ctx.header("X-User-Id")))) {
                ctx.status(404).json(Map.of("error", "Venta no encontrada"));
                return;
            }
            ctx.json(Map.of(
                    "detalles", detVentaCtrl.listarPorVenta(id),
                    "pagos", ventaHistCtrl.listarPagosPorVenta(id)
            ));
        });

        app.get("/api/historial/compras", ctx -> {
            String fechaStr = ctx.queryParam("fecha");
            LocalDate fecha = (fechaStr != null && !fechaStr.isEmpty()) ? LocalDate.parse(fechaStr) : LocalDate.now();
            ctx.json(compraHistCtrl.listarComprasPorFecha(fecha));
        });
        app.get("/api/historial/compras/{id}", ctx -> {
            int id = Integer.parseInt(ctx.pathParam("id"));
            ctx.json(detCompraCtrl.listarPorCompra(id));
        });

        app.get("/api/movimientos", ctx -> ctx.json(movCtrl.listarMovimientos()));
        // --- RUTAS EXTRA PARA LA INTERFAZ 2.0 ---
        // Listar productos desactivados y reactivar
        app.get("/api/productos/desactivados", ctx -> ctx.json(productoCtrl.listarProductosDesactivados()));
        app.put("/api/productos/{id}/reactivar", ctx -> {
            int id = Integer.parseInt(ctx.pathParam("id"));
            ctx.json(Map.of("ok", productoCtrl.reactivarProducto(id)));
        });

        // Registrar salida manual / merma de inventario
        app.post("/api/inventario/salida", ctx -> {
            SalidaInventarioRequest body = ctx.bodyAsClass(SalidaInventarioRequest.class);
            ctx.json(Map.of("ok", productoCtrl.registrarSalidaInventario(
                    body.idProducto, body.cantidad, body.tipo, body.referencia)));
        });
        // 8. MÓDULO INTELIGENCIA COMERCIAL Y REPOSICIÓN (HACKATHON 2026)
        app.get("/api/inteligencia/metricas", ctx -> {
            Integer tiendaId;
            try {
                tiendaId = parsearFiltroTiendaInteligencia(ctx.queryParam("tiendaId"));
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("error", "tiendaId debe ser un identificador numérico positivo"));
                return;
            }
            ctx.json(obtenerMetricasInteligencia(prediccionDAO, tiendaId));
        });

        app.get("/api/inteligencia/resumen", ctx -> {
            Integer tiendaId;
            try {
                tiendaId = parsearFiltroTiendaInteligencia(ctx.queryParam("tiendaId"));
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("error", "tiendaId debe ser un identificador numérico positivo"));
                return;
            }
            ctx.json(calcularResumenInteligencia(prediccionDAO, tiendaId));
        });

        app.get("/api/inteligencia/serie", ctx -> {
            String familia = ctx.queryParam("familia");
            if (familia == null || familia.isBlank()) {
                ctx.status(400).json(Map.of("error", "El parámetro familia es obligatorio"));
                return;
            }
            int tiendaId;
            try {
                tiendaId = parsearTiendaSeleccionadaInteligencia(ctx.queryParam("tiendaId"));
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("error", "tiendaId debe ser un identificador numérico"));
                return;
            }
            LocalDate hoy = LocalDate.now(ZoneId.of("America/Santiago"));
            LocalDate fechaCorte;
            try {
                String fechaCorteParam = ctx.queryParam("fechaCorte");
                fechaCorte = fechaCorteParam == null || fechaCorteParam.isBlank()
                        ? hoy : LocalDate.parse(fechaCorteParam);
            } catch (DateTimeParseException e) {
                ctx.status(400).json(Map.of("error", "fechaCorte debe tener formato YYYY-MM-DD"));
                return;
            }
            if (fechaCorte.isAfter(hoy)) {
                ctx.status(400).json(Map.of("error", "fechaCorte no puede ser posterior a hoy"));
                return;
            }
            Map<String, Object> resultado = calcularSerieTemporal(familia, tiendaId, fechaCorte, hoy);
            ctx.json(resultado);
        });

        app.get("/api/inteligencia/analisis-anual", ctx -> {
            String familia = ctx.queryParam("familia");
            if (familia == null || familia.isBlank()) {
                ctx.status(400).json(Map.of("error", "El parámetro familia es obligatorio"));
                return;
            }
            String tiendaParam = ctx.queryParam("tiendaId");
            if (tiendaParam == null || tiendaParam.isBlank()) tiendaParam = ctx.queryParam("tienda");
            int tiendaId;
            try {
                tiendaId = parsearTiendaSeleccionadaInteligencia(tiendaParam);
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("error", "tiendaId debe ser un identificador numérico"));
                return;
            }
            LocalDate hoy = LocalDate.now(ZoneId.of("America/Santiago"));
            LocalDate fechaCorte;
            try {
                String fechaCorteParam = ctx.queryParam("fechaCorte");
                fechaCorte = fechaCorteParam == null || fechaCorteParam.isBlank()
                        ? hoy : LocalDate.parse(fechaCorteParam);
            } catch (DateTimeParseException e) {
                ctx.status(400).json(Map.of("error", "fechaCorte debe tener formato YYYY-MM-DD"));
                return;
            }
            if (fechaCorte.isAfter(hoy)) {
                ctx.status(400).json(Map.of("error", "fechaCorte no puede ser posterior a hoy"));
                return;
            }
            ctx.json(calcularAnalisisAnual(familia, tiendaId, fechaCorte));
        });

        app.post("/api/inteligencia/importar-historial", ctx -> {
            ImportarHistorialRequest body = ctx.bodyAsClass(ImportarHistorialRequest.class);
            try {
                ctx.json(importarHistorial(body, Integer.parseInt(ctx.header("X-User-Id"))));
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("ok", false, "error", e.getMessage()));
            }
        });

        app.get("/api/inteligencia/configuracion", ctx -> ctx.json(Map.of(
                "telefonoDestinoDefault", Optional.ofNullable(
                        obtenerEnvPreferido("WHATSAPP_DESTINO", "WHATSAPP_DESTINO_DEFAULT")).orElse("")
        )));

        app.get("/api/inteligencia/estado-ia", ctx -> ctx.json(Map.of(
                "geminiConfigurado", variableEntornoConfigurada("GEMINI_API_KEY"),
                "modelo", "gemini-3.5-flash-lite",
                "whatsappCloudActivo", variableEntornoConfigurada("WHATSAPP_TOKEN")
        )));

        app.post("/api/inteligencia/copiloto", ctx -> {
            CopilotoRequest body = ctx.bodyAsClass(CopilotoRequest.class);
            String pregunta = body == null || body.pregunta == null || body.pregunta.isBlank()
                    ? "¿Qué debo reponer urgente?" : body.pregunta.trim();
            String contextoJson;
            try {
                contextoJson = construirContextoValidadoJSON(
                        body == null ? null : body.tiendaId,
                        body == null ? null : body.familia,
                        body == null ? null : body.fechaCorte,
                        body == null ? null : body.modoEnfoque
                );
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("error", e.getMessage()));
                return;
            }

            try {
                Map<String, Object> decision;
                if (variableEntornoConfigurada("GEMINI_API_KEY")) {
                    decision = consultarGeminiDecision(pregunta, contextoJson);
                } else {
                    Map<String, String> respaldo = generarDecisionDeterminista(contextoJson);
                    decision = decisionConOrigen(respaldo, "Motor de Reglas (Sin API Key)", false, "SIN_API_KEY");
                }
                Map<String, Object> resultado = new LinkedHashMap<>();
                resultado.put("respuesta", decision.get("decision_web"));
                resultado.put("mensajeWhatsapp", decision.get("mensaje_whatsapp"));
                resultado.put("origen", decision.get("origen"));
                resultado.put("geminiActivo", decision.get("geminiActivo"));
                if (decision.containsKey("motivoFallo")) resultado.put("motivoFallo", decision.get("motivoFallo"));
                ctx.json(resultado);
            } catch (IOException e) {
                ctx.status(502).json(Map.of("error", "Gemini no pudo procesar la consulta"));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                ctx.status(502).json(Map.of("error", "La consulta a Gemini fue interrumpida"));
            }
        });

        app.post("/api/inteligencia/whatsapp-enviar", ctx -> {
            WhatsAppReporteRequest body = ctx.bodyAsClass(WhatsAppReporteRequest.class);
            String contextoJson;
            try {
                contextoJson = construirContextoValidadoJSON(
                        body == null ? null : body.tiendaId,
                        body == null ? null : body.familia,
                        body == null ? null : body.fechaCorte
                );
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("error", e.getMessage()));
                return;
            }

            String telefonoConfigurado = body == null || body.telefono == null || body.telefono.isBlank()
                    ? obtenerEnv("WHATSAPP_DESTINO_DEFAULT") : body.telefono;
            String telefonoNormalizado;
            try {
                telefonoNormalizado = normalizarTelefonoWhatsApp(telefonoConfigurado);
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("error", e.getMessage()));
                return;
            }

            String mensaje = body == null || body.mensajePersonalizado == null
                    ? "" : body.mensajePersonalizado.trim();
            try {
                if (mensaje.isBlank()) {
                    Map<String, Object> decision;
                    if (variableEntornoConfigurada("GEMINI_API_KEY")) {
                        decision = consultarGeminiDecision(
                                "Genera el reporte ejecutivo diario de reposición urgente y oportunidades comerciales",
                                contextoJson);
                    } else {
                        Map<String, String> respaldo = generarDecisionDeterminista(contextoJson);
                        decision = Map.of("mensaje_whatsapp", respaldo.get("mensaje_whatsapp"));
                    }
                    mensaje = String.valueOf(decision.get("mensaje_whatsapp"));
                }

                String waLink = construirWaLink(telefonoNormalizado, mensaje);
                boolean enviadoDirecto = false;
                if (variableEntornoConfigurada("WHATSAPP_TOKEN")
                        && variableEntornoConfigurada("WHATSAPP_PHONE_NUMBER_ID")) {
                    enviarWhatsAppCloud(telefonoNormalizado, mensaje);
                    enviadoDirecto = true;
                }
                ctx.json(Map.of(
                        "enviadoDirecto", enviadoDirecto,
                        "mensajeGenerado", mensaje,
                        "waLink", waLink
                ));
            } catch (IOException e) {
                ctx.status(502).json(Map.of("error", "No fue posible generar o enviar el reporte"));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                ctx.status(502).json(Map.of("error", "El envío del reporte fue interrumpido"));
            }
        });

        app.post("/api/whatsapp/enviar", ctx -> {
            WhatsAppEnviarRequest body = ctx.bodyAsClass(WhatsAppEnviarRequest.class);
            String mensaje = body == null || body.mensaje == null ? "" : body.mensaje.trim();
            if (mensaje.isBlank()) {
                ctx.status(400).json(Map.of("error", "El mensaje no puede estar vacío"));
                return;
            }

            String telefonoConfigurado = body == null || body.telefono == null || body.telefono.isBlank()
                    ? obtenerEnvPreferido("WHATSAPP_DESTINO", "WHATSAPP_DESTINO_DEFAULT") : body.telefono;
            String telefono;
            try {
                telefono = normalizarTelefonoWhatsAppCloud(telefonoConfigurado);
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("error", e.getMessage()));
                return;
            }

            String token = obtenerEnv("WHATSAPP_TOKEN");
            String phoneId = obtenerEnvPreferido("WHATSAPP_PHONE_ID", "WHATSAPP_PHONE_NUMBER_ID");
            if (token == null || token.isBlank() || phoneId == null || phoneId.isBlank()) {
                ctx.json(Map.of(
                        "enviado", false,
                        "modo", "FALLBACK_WEB",
                        "waUrl", construirWaLink(telefono, mensaje),
                        "detalle", "Faltan credenciales en .env, usando enlace directo"
                ));
                return;
            }

            try {
                enviarWhatsAppCloud(telefono, mensaje, phoneId, token);
                ctx.json(Map.of("enviado", true, "modo", "CLOUD_API"));
            } catch (IOException e) {
                System.err.println("Error al enviar WhatsApp Cloud API: " + e.getMessage());
                ctx.status(502).json(Map.of("error", "Meta no pudo enviar el mensaje de WhatsApp"));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                ctx.status(502).json(Map.of("error", "El envío de WhatsApp fue interrumpido"));
            }
        });

        app.post("/api/inteligencia/asistente", ctx -> {
            AsistenteRequest body = ctx.bodyAsClass(AsistenteRequest.class);
            String pregunta = (body == null || body.pregunta == null || body.pregunta.isBlank())
                    ? "¿Qué productos debo reponer urgente?" : body.pregunta.trim();
            Integer tiendaFiltro = body != null ? body.tiendaId : null;
            boolean consultaGlobal = esConsultaGlobalAsistente(pregunta)
                    || body == null || body.familia == null || body.familia.isBlank();
            List<MetricaReposicion> contexto;
            if (!consultaGlobal && body.tiendaId != null) {
                contexto = obtenerMetricasInteligencia(prediccionDAO, tiendaFiltro).stream()
                        .filter(metrica -> metrica.familia().equalsIgnoreCase(body.familia))
                        .toList();
            } else {
                contexto = obtenerMetricasInteligencia(prediccionDAO, tiendaFiltro);
            }

            Map<String, Object> respuesta = asistenteIA.responderConsulta(pregunta, contexto);
            if ("RESPALDO_REGLAS".equals(respuesta.get("origen"))) {
                ctx.json(Map.of(
                        "origen", "RESPALDO_REGLAS",
                        "respuesta", generarRespuestaRespaldo(pregunta, contexto, consultaGlobal)
                ));
                return;
            }
            ctx.json(respuesta);
        });

        // Filtro de seguridad RBAC en API para rutas exclusivas de ADMIN
        app.before("/api/*", ctx -> {
            String path = ctx.path();
            if ("/api/login".equals(path)) {
                return;
            }
            String method = ctx.method().name();
            String rol = ctx.header("X-User-Role");
            int idUsuario;
            try {
                idUsuario = Integer.parseInt(ctx.header("X-User-Id"));
            } catch (NumberFormatException | NullPointerException e) {
                ctx.status(401).json(Map.of("ok", false, "error", "Sesión inválida"));
                ctx.skipRemainingHandlers();
                return;
            }
            if ((!"ADMIN".equalsIgnoreCase(rol) && !"VENDEDOR".equalsIgnoreCase(rol))
                    || !usuarioDAO.esUsuarioActivoConRol(idUsuario, rol.toUpperCase())) {
                ctx.status(401).json(Map.of("ok", false, "error", "Sesión inválida o cuenta suspendida"));
                ctx.skipRemainingHandlers();
                return;
            }
            boolean esAdmin = "ADMIN".equalsIgnoreCase(rol);

            boolean requiereAdmin = path.startsWith("/api/usuarios")
                    || path.startsWith("/api/compras")
                    || path.startsWith("/api/inventario/")
                    || (path.startsWith("/api/productos") && (!method.equals("GET")
                        || path.equals("/api/productos/desactivados")
                        || path.endsWith("/reactivar")
                        || path.equals("/api/productos/stock-bajo")))
                    || (path.startsWith("/api/categorias") && !method.equals("GET"))
                    || path.startsWith("/api/historial/compras")
                    || path.equals("/api/movimientos")
                    || path.equals("/api/dashboard")
                    || path.equals("/api/inteligencia/importar-historial");

            if (requiereAdmin && !esAdmin) {
                ctx.status(403).json(Map.of("ok", false, "error", "Acceso denegado: requiere rol ADMIN"));
                ctx.skipRemainingHandlers();
            }
        });

        // Gestión de usuarios
        app.get("/api/usuarios", ctx -> ctx.json(usuarioDAO.listarUsuarios()));

        app.post("/api/usuarios", ctx -> {
            UsuarioRequest body = ctx.bodyAsClass(UsuarioRequest.class);
            if (body == null || body.nombre == null || body.nombre.isBlank()
                    || body.correo == null || body.correo.isBlank()
                    || body.contrasena == null || body.contrasena.length() < 4) {
                ctx.status(400).json(Map.of("ok", false,
                        "error", "Nombre, correo y contraseña de al menos 4 caracteres son obligatorios"));
                return;
            }
            String rol = body.rol == null ? "VENDEDOR" : body.rol;
            try {
                boolean ok = usuarioDAO.registrarUsuario(body.nombre, body.correo, body.contrasena, rol);
                ctx.json(Map.of("ok", ok));
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("ok", false, "error", e.getMessage()));
            }
        });

        app.put("/api/usuarios/{id}/rol", ctx -> {
            RolUsuarioRequest body = ctx.bodyAsClass(RolUsuarioRequest.class);
            if (body == null || body.rol == null) {
                ctx.status(400).json(Map.of("ok", false, "error", "El campo rol es obligatorio"));
                return;
            }
            int id;
            try {
                id = Integer.parseInt(ctx.pathParam("id"));
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("ok", false, "error", "Id de usuario inválido"));
                return;
            }
            try {
                if (!usuarioDAO.cambiarRol(id, body.rol)) {
                    ctx.status(404).json(Map.of("ok", false, "error", "Usuario no encontrado"));
                    return;
                }
                ctx.json(Map.of("ok", true));
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("ok", false, "error", e.getMessage()));
            }
        });

        app.put("/api/usuarios/{id}/estado", ctx -> {
            EstadoUsuarioRequest body = ctx.bodyAsClass(EstadoUsuarioRequest.class);
            if (body == null || body.activo == null) {
                ctx.status(400).json(Map.of("ok", false, "error", "El campo activo es obligatorio"));
                return;
            }
            int id;
            try {
                id = Integer.parseInt(ctx.pathParam("id"));
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("ok", false, "error", "Id de usuario inválido"));
                return;
            }
            if (!usuarioDAO.cambiarEstado(id, body.activo)) {
                ctx.status(404).json(Map.of("ok", false, "error", "Usuario no encontrado"));
                return;
            }
            ctx.json(Map.of("ok", true));
        });

        app.put("/api/usuarios/{id}/password", ctx -> {
            PasswordUsuarioRequest body = ctx.bodyAsClass(PasswordUsuarioRequest.class);
            if (body == null || body.password == null || body.password.length() < 4) {
                ctx.status(400).json(Map.of("ok", false,
                        "error", "La contraseña debe tener al menos 4 caracteres"));
                return;
            }
            int id;
            try {
                id = Integer.parseInt(ctx.pathParam("id"));
            } catch (NumberFormatException e) {
                ctx.status(400).json(Map.of("ok", false, "error", "Id de usuario inválido"));
                return;
            }
            try {
                if (!usuarioDAO.actualizarContrasena(id, body.password)) {
                    ctx.status(404).json(Map.of("ok", false, "error", "Usuario no encontrado"));
                    return;
                }
                ctx.json(Map.of("ok", true));
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("ok", false, "error", e.getMessage()));
            }
        });

        System.out.println("====================================================");
        System.out.println(" STOCKPYME WEB ACTIVO EN: http://localhost:8080");
        System.out.println("====================================================");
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
            } catch (IOException e) {
                System.err.println("No se pudo leer " + ruta + ": " + e.getMessage());
            }
        }
        return null;
    }

    private static boolean variableEntornoConfigurada(String nombre) {
        String valor = obtenerEnv(nombre);
        return valor != null && !valor.isBlank();
    }

    private static String construirContextoValidadoJSON(
            Integer tiendaId, String familiaActiva, String fechaCorte) {
        return construirContextoValidadoJSON(tiendaId, familiaActiva, fechaCorte, "GLOBAL");
    }

    private static String construirContextoValidadoJSON(
            Integer tiendaId, String familiaActiva, String fechaCorte, String modoEnfoque) {
        if (tiendaId != null && tiendaId < 1) {
            throw new IllegalArgumentException("tiendaId debe ser un identificador numérico positivo");
        }
        String modo = modoEnfoque == null || modoEnfoque.isBlank()
                ? "GLOBAL" : modoEnfoque.trim().toUpperCase(Locale.ROOT);
        if (!modo.equals("GLOBAL") && !modo.equals("CATEGORIA")) {
            throw new IllegalArgumentException("modoEnfoque debe ser GLOBAL o CATEGORIA");
        }
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Santiago"));
        LocalDate fecha = hoy;
        if (fechaCorte != null && !fechaCorte.isBlank()) {
            try {
                fecha = LocalDate.parse(fechaCorte);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("fechaCorte debe tener formato YYYY-MM-DD");
            }
            if (fecha.isAfter(hoy)) {
                throw new IllegalArgumentException("fechaCorte no puede ser posterior a hoy");
            }
        }

        List<MetricaReposicion> metricas = obtenerMetricasInteligencia(new PrediccionDAO(), null);
        Map<String, Object> contexto = new LinkedHashMap<>();

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("fecha_corte", fecha.toString());
        meta.put("modo_enfoque", modo);
        meta.put("fuente_datos_activa",
                "Kaggle histórico para Sucursales 1 y 2; POS a escala local con índice estacional Kaggle para Sucursal 3");
        meta.put("instruccion_alcance", modo.equals("GLOBAL")
                ? "Analiza todas las sucursales y el negocio completo."
                : "Analiza exclusivamente la categoría y sucursal seleccionadas; no atribuyas a ellas los totales globales.");
        contexto.put("meta_contexto", meta);

        BigDecimal pedidoGlobal = BigDecimal.ZERO;
        BigDecimal perdidaGlobal = BigDecimal.ZERO;
        int criticasGlobal = 0;
        int bloqueadasGlobal = 0;
        for (MetricaReposicion metrica : metricas) {
            if (esCriticaReposicion(metrica)) criticasGlobal++;
            pedidoGlobal = pedidoGlobal.add(cantidadPedidoReposicion(metrica));
            perdidaGlobal = perdidaGlobal.add(valorSeguro(metrica.ventaPerdidaTotal()).max(BigDecimal.ZERO));
            if (metrica.ocultarEnOnline()) bloqueadasGlobal++;
        }
        Map<String, Object> actividadPos = consultarActividadPosHoy(hoy);
        Map<String, Object> resumenGlobal = new LinkedHashMap<>();
        resumenGlobal.put("familias_en_riesgo_quiebre_global", formatearConteo(criticasGlobal, "familias"));
        resumenGlobal.put("pedido_sugerido_total_global", formatearUnidades(pedidoGlobal));
        resumenGlobal.put("perdida_acumulada_total_global", formatearDinero(perdidaGlobal));
        resumenGlobal.put("familias_bloqueadas_en_web_global", formatearConteo(bloqueadasGlobal, "familias"));
        resumenGlobal.put("actividad_pos_hoy", actividadPos);
        contexto.put("resumen_global_negocio", resumenGlobal);

        List<Map<String, Object>> sucursales = new ArrayList<>();
        for (int idSucursal = 1; idSucursal <= 3; idSucursal++) {
            int sucursalActual = idSucursal;
            List<MetricaReposicion> metricasSucursal = metricas.stream()
                    .filter(metrica -> metrica.tiendaId() == sucursalActual).toList();
            int criticas = 0;
            int bloqueadas = 0;
            BigDecimal pedido = BigDecimal.ZERO;
            BigDecimal perdida = BigDecimal.ZERO;
            for (MetricaReposicion metrica : metricasSucursal) {
                if (esCriticaReposicion(metrica)) criticas++;
                if (metrica.ocultarEnOnline()) bloqueadas++;
                pedido = pedido.add(cantidadPedidoReposicion(metrica));
                perdida = perdida.add(valorSeguro(metrica.ventaPerdidaTotal()).max(BigDecimal.ZERO));
            }
            Map<String, Object> sucursal = new LinkedHashMap<>();
            sucursal.put("tienda_id", String.valueOf(idSucursal));
            sucursal.put("sucursal", limpiarNombreSucursal(null, idSucursal));
            sucursal.put("criticas_menos_3_dias", formatearConteo(criticas, "familias"));
            sucursal.put("pedido_sugerido_sucursal", formatearUnidades(pedido));
            sucursal.put("perdida_sucursal", formatearDinero(perdida));
            sucursal.put("bloqueadas_web_sucursal", formatearConteo(bloqueadas, "familias"));
            sucursales.add(sucursal);
        }
        contexto.put("resumen_por_sucursal", sucursales);

        List<Map<String, Object>> tablero = new ArrayList<>();
        for (MetricaReposicion metrica : metricas) {
            Map<String, Object> fila = new LinkedHashMap<>();
            fila.put("tienda_id", String.valueOf(metrica.tiendaId()));
            fila.put("sucursal", limpiarNombreSucursal(metrica.tiendaNombre(), metrica.tiendaId()));
            fila.put("categoria", traducirFamilia(metrica.familia()));
            fila.put("importancia_abc", traducirImportanciaAbc(metrica.clasificacionAbc()));
            fila.put("stock_actual", formatearUnidades(metrica.stockActualEstimado()));
            fila.put("punto_reorden", formatearUnidades(metrica.puntoReorden()));
            fila.put("reserva_minima_seguridad", formatearUnidades(metrica.stockMinimoDinamico()));
            fila.put("duracion_estimada", formatearDias(metrica.diasHastaQuiebre()));
            String estadoReposicion = estadoReposicion(metrica);
            fila.put("estado_reposicion", estadoReposicion);
            BigDecimal cantidadPedido = cantidadPedidoReposicion(metrica);
            fila.put("pedido_sugerido", cantidadPedido.signum() > 0
                    ? formatearUnidades(cantidadPedido) : "Sin pedido requerido");
            fila.put("estado_tienda_web", metrica.ocultarEnOnline()
                    ? "Bloqueada en Web (Protección quiebre)" : "Visible en Web");
            fila.put("perdida_registrada", formatearDinero(metrica.ventaPerdidaTotal()));
            fila.put("diagnostico_sistema", diagnosticoReposicion(metrica));
            fila.put("recomendacion_comercial", estadoReposicion.equals("VENTA_LENTA")
                    ? "Lanzar oferta para recuperar caja y mejorar visibilidad web"
                    : estadoReposicion.equals("STOCK_CRITICO")
                        ? "Reponer según la cantidad sugerida y priorizar el riesgo de quiebre"
                        : "Mantener nivel de stock");
            tablero.add(fila);
        }
        contexto.put("tablero_completo_familias", tablero);

        Map<String, Object> foco = construirFocoCategoria(metricas, familiaActiva, tiendaId, fecha, hoy);
        contexto.put("foco_categoria_seleccionada", foco);
        try {
            return new ObjectMapper().writeValueAsString(contexto);
        } catch (IOException e) {
            throw new IllegalStateException("No fue posible serializar el contexto de inteligencia", e);
        }
    }

    private static Map<String, Object> construirFocoCategoria(
            List<MetricaReposicion> metricas, String familia, Integer tiendaId, LocalDate fecha, LocalDate hoy) {
        MetricaReposicion seleccionada = null;
        if (familia != null && !familia.isBlank()) {
            int tienda = tiendaId == null ? 1 : tiendaId;
            String familiaNormalizada = normalizarFamilia(familia);
            seleccionada = metricas.stream()
                    .filter(metrica -> metrica.tiendaId() == tienda
                            && normalizarFamilia(metrica.familia()).equals(familiaNormalizada))
                    .findFirst().orElse(null);
        }
        Map<String, Object> foco = new LinkedHashMap<>();
        if (seleccionada == null) {
            foco.put("sucursal", "Sin sucursal seleccionada");
            foco.put("categoria", "Sin categoría seleccionada");
            foco.put("importancia_abc", "Sin dato");
            foco.put("precision_pronostico_ia", "Sin dato");
            foco.put("precision_promedio_tradicional", "Sin dato");
            foco.put("ventaja_ia_sobre_tradicional", "Sin dato");
            foco.put("tendencia_anual_yoy", "Sin dato");
            foco.put("dia_mas_fuerte", "Sin dato");
            foco.put("dia_mas_flojo", "Sin dato");
            foco.put("mes_mayor_demanda", "Sin dato");
            foco.put("mes_menor_demanda", "Sin dato");
            return foco;
        }
        int tienda = seleccionada.tiendaId();
        Map<String, Object> serie = calcularSerieTemporal(seleccionada.familia(), tienda, fecha, hoy);
        Map<String, Object> anual = calcularAnalisisAnual(seleccionada.familia(), tienda, fecha);
        BigDecimal precisionIA = (BigDecimal) serie.get("aciertoIA");
        BigDecimal precisionTradicional = (BigDecimal) serie.get("aciertoBaseline");
        foco.put("sucursal", limpiarNombreSucursal(seleccionada.tiendaNombre(), tienda));
        foco.put("categoria", traducirFamilia(seleccionada.familia()));
        foco.put("importancia_abc", traducirImportanciaAbc(seleccionada.clasificacionAbc()));
        foco.put("estado_reposicion", estadoReposicion(seleccionada));
        foco.put("diagnostico_reposicion", diagnosticoReposicion(seleccionada));
        BigDecimal cantidadPedido = cantidadPedidoReposicion(seleccionada);
        foco.put("pedido_sugerido", cantidadPedido.signum() > 0
                ? formatearUnidades(cantidadPedido) : "Sin pedido requerido");
        foco.put("precision_pronostico_ia", formatearPorcentaje(precisionIA));
        foco.put("precision_promedio_tradicional", formatearPorcentaje(precisionTradicional));
        foco.put("ventaja_ia_sobre_tradicional", precisionIA == null || precisionTradicional == null
                ? "Sin dato" : formatearPuntosPorcentuales(precisionIA.subtract(precisionTradicional)));
        foco.put("tendencia_anual_yoy", formatearPorcentaje((BigDecimal) anual.get("crecimientoYoY")));
        foco.put("dia_mas_fuerte", formatearDiaAnual(anual, "mejorDiaSemana", "mejorDiaIndice"));
        foco.put("dia_mas_flojo", formatearDiaAnual(anual, "peorDiaSemana", "peorDiaIndice"));
        foco.put("mes_mayor_demanda", anual.get("mesPeak"));
        foco.put("mes_menor_demanda", anual.get("mesValle"));
        return foco;
    }

    private static Map<String, Object> consultarActividadPosHoy(LocalDate hoy) {
        String sql = """
                WITH ventas_hoy AS (
                    SELECT id_venta, total
                    FROM venta
                    WHERE (fecha AT TIME ZONE 'America/Santiago')::date = ?
                ), actividad AS (
                    SELECT COALESCE(SUM(dv.cantidad), 0) AS unidades
                    FROM ventas_hoy v
                    JOIN detalle_venta dv ON dv.id_venta = v.id_venta
                )
                SELECT COALESCE((SELECT SUM(total) FROM ventas_hoy), 0) AS ventas_clp,
                       actividad.unidades,
                       (SELECT COUNT(*) FROM ventas_hoy) AS boletas
                FROM actividad
                """;
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setObject(1, hoy);
            try (ResultSet resultado = sentencia.executeQuery()) {
                resultado.next();
                Map<String, Object> actividad = new LinkedHashMap<>();
                actividad.put("ventas_registradas_hoy_clp", formatearDinero(resultado.getBigDecimal("ventas_clp")));
                actividad.put("unidades_vendidas_hoy", formatearUnidades(resultado.getBigDecimal("unidades")));
                actividad.put("boletas_emitidas_hoy", formatearConteo(resultado.getLong("boletas"), "boletas"));
                return actividad;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al consultar actividad POS de hoy: " + e.getMessage(), e);
        }
    }

    private static boolean esCriticaReposicion(MetricaReposicion metrica) {
        return valorSeguro(metrica.stockActualEstimado())
                .compareTo(valorSeguro(metrica.puntoReorden())) <= 0;
    }

    private static BigDecimal valorSeguro(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private static String traducirImportanciaAbc(String clasificacion) {
        if (clasificacion == null) return "Sin dato";
        return switch (clasificacion.trim().toUpperCase(Locale.ROOT)) {
            case "A" -> "Clase A (Alta rotación)";
            case "B" -> "Clase B (Media rotación)";
            case "C" -> "Clase C (Baja rotación)";
            default -> "Sin dato";
        };
    }

    private static NumberFormat formatoNumeroChile(int decimales) {
        NumberFormat formato = NumberFormat.getNumberInstance(Locale.forLanguageTag("es-CL"));
        formato.setGroupingUsed(true);
        formato.setMinimumFractionDigits(0);
        formato.setMaximumFractionDigits(decimales);
        return formato;
    }

    private static String formatearUnidades(BigDecimal valor) {
        return valor == null ? "Sin dato"
                : formatoNumeroChile(0).format(valor.setScale(0, RoundingMode.HALF_UP)) + " u.";
    }

    private static String formatearDinero(BigDecimal valor) {
        return valor == null ? "Sin dato" : "$" + formatoNumeroChile(0).format(valor) + " CLP";
    }

    private static String formatearDias(BigDecimal valor) {
        return valor == null ? "Sin dato" : formatoNumeroChile(1).format(valor) + " días";
    }

    private static String formatearPorcentaje(BigDecimal valor) {
        return valor == null ? "Sin dato" : formatoNumeroChile(2).format(valor) + "%";
    }

    private static String formatearPuntosPorcentuales(BigDecimal valor) {
        if (valor == null) return "Sin dato";
        String signo = valor.signum() > 0 ? "+" : "";
        return signo + formatoNumeroChile(2).format(valor) + " puntos porcentuales";
    }

    private static String formatearConteo(long cantidad, String unidad) {
        return formatoNumeroChile(0).format(cantidad) + " " + unidad;
    }

    private static String formatearDiaAnual(Map<String, Object> anual, String nombreClave, String indiceClave) {
        Object nombre = anual.get(nombreClave);
        Object indice = anual.get(indiceClave);
        if (nombre == null || indice == null) return "Sin dato";
        BigDecimal porcentaje = new BigDecimal(String.valueOf(indice));
        String dia = String.valueOf(nombre).replaceFirst("\\s*\\([^)]+\\)$", "");
        String signo = porcentaje.signum() > 0 ? "+" : "";
        return dia + " (" + signo + formatoNumeroChile(0).format(porcentaje) + "%)";
    }

    private static Map<String, Object> consultarGeminiDecision(String pregunta, String contextoJson)
            throws IOException, InterruptedException {
        String apiKey = obtenerEnv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            Map<String, String> respaldo = generarDecisionDeterminista(contextoJson);
            return decisionConOrigen(respaldo, "Motor de Reglas (Sin API Key)", false, "SIN_API_KEY");
        }

        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> solicitudGemini = Map.of(
                "systemInstruction", Map.of(
                        "parts", List.of(Map.of("text", SYSTEM_INSTRUCTION_GEMINI))
                ),
                "contents", List.of(Map.of(
                        "role", "user",
                        "parts", List.of(Map.of("text",
                                "Pregunta del usuario: " + pregunta + "\n\nContexto JSON validado:\n" + contextoJson))
                )),
                "generationConfig", Map.of("temperature", 0.2, "responseMimeType", "application/json")
        );
        String uri = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key="
                + URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(uri))
                .timeout(Duration.ofSeconds(45))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(solicitudGemini)))
                .build();
        HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            System.err.println("Gemini HTTP " + response.statusCode() + ": " + response.body());
            if (response.statusCode() == 429 || response.statusCode() == 503) {
                return decisionConOrigen(generarDecisionDeterminista(contextoJson),
                        "Respaldo Local (API Saturada)", false, "SATURADO");
            }
            return decisionConOrigen(
                    generarDecisionDeterminista(contextoJson), "Respaldo Local", false, "ERROR_API");
        }
        JsonNode texto = mapper.readTree(response.body()).path("candidates").path(0)
                .path("content").path("parts").path(0).path("text");
        if (!texto.isTextual()) throw new IOException("Gemini devolvió una respuesta vacía");
        JsonNode decision = mapper.readTree(texto.asText());
        if (!decision.isObject() || decision.size() != 2
                || !decision.path("decision_web").isTextual()
                || !decision.path("mensaje_whatsapp").isTextual()) {
            throw new IOException("Gemini no devolvió las claves esperadas");
        }
        return decisionConOrigen(Map.of(
                "decision_web", decision.get("decision_web").asText(),
                "mensaje_whatsapp", decision.get("mensaje_whatsapp").asText()
        ), "Gemini 3.5 Flash Lite", true);
    }

    private static Map<String, Object> decisionConOrigen(
            Map<String, String> decision, String origen, boolean geminiActivo) {
        return decisionConOrigen(decision, origen, geminiActivo, null);
    }

    private static Map<String, Object> decisionConOrigen(
            Map<String, String> decision, String origen, boolean geminiActivo, String motivoFallo) {
        Map<String, Object> resultado = new LinkedHashMap<>();
        resultado.put("decision_web", decision.get("decision_web"));
        resultado.put("mensaje_whatsapp", decision.get("mensaje_whatsapp"));
        resultado.put("origen", origen);
        resultado.put("geminiActivo", geminiActivo);
        if (motivoFallo != null) resultado.put("motivoFallo", motivoFallo);
        return resultado;
    }

    private static Map<String, String> generarDecisionDeterminista(String contextoJson) throws IOException {
        JsonNode contexto = new ObjectMapper().readTree(contextoJson);
        JsonNode meta = contexto.path("meta_contexto");
        JsonNode resumen = contexto.path("resumen_global_negocio");
        StringBuilder web = new StringBuilder();
        StringBuilder whatsapp = new StringBuilder("*Reporte de reposición* 📦");
        if ("CATEGORIA".equals(meta.path("modo_enfoque").asText())) {
            JsonNode foco = contexto.path("foco_categoria_seleccionada");
            web.append("**").append(valorJson(foco, "categoria")).append(" · ")
                    .append(valorJson(foco, "sucursal")).append("** (")
                    .append(valorJson(foco, "importancia_abc")).append(")\n")
                    .append("• **Precisión del pronóstico:** ")
                    .append(valorJson(foco, "precision_pronostico_ia"))
                    .append("\n• **Precisión tradicional:** ")
                    .append(valorJson(foco, "precision_promedio_tradicional"))
                    .append("\n• **Variación anual:** ").append(valorJson(foco, "tendencia_anual_yoy"))
                    .append("\n• **Demanda:** más fuerte ").append(valorJson(foco, "dia_mas_fuerte"))
                    .append("; más baja ").append(valorJson(foco, "dia_mas_flojo"))
                    .append("; meses ").append(valorJson(foco, "mes_mayor_demanda"))
                    .append(" y ").append(valorJson(foco, "mes_menor_demanda")).append('.');
            whatsapp.append("\n*").append(valorJson(foco, "categoria")).append("* · ")
                    .append(valorJson(foco, "sucursal")).append(" (")
                    .append(valorJson(foco, "importancia_abc")).append(")")
                    .append("\n• Precisión del pronóstico: ").append(valorJson(foco, "precision_pronostico_ia"))
                    .append("\n• Variación anual: ").append(valorJson(foco, "tendencia_anual_yoy"))
                    .append("\n• Mes de mayor demanda: ").append(valorJson(foco, "mes_mayor_demanda"));
        } else {
            web.append("**Resumen de todo el negocio**\n• **Familias en riesgo:** ")
                    .append(valorJson(resumen, "familias_en_riesgo_quiebre_global"))
                    .append("\n• **Pedido sugerido:** ")
                    .append(valorJson(resumen, "pedido_sugerido_total_global"))
                    .append("\n• **Pérdida registrada:** ")
                    .append(valorJson(resumen, "perdida_acumulada_total_global"))
                    .append("\n• **Actividad POS de hoy:** ")
                    .append(valorJson(resumen.path("actividad_pos_hoy"), "ventas_registradas_hoy_clp"));
            whatsapp.append("\n• Familias en riesgo: ")
                    .append(valorJson(resumen, "familias_en_riesgo_quiebre_global"))
                    .append("\n• Pedido sugerido: ").append(valorJson(resumen, "pedido_sugerido_total_global"))
                    .append("\n• Pérdida registrada: ").append(valorJson(resumen, "perdida_acumulada_total_global"));
            JsonNode tablero = contexto.path("tablero_completo_familias");
            int destacadas = 0;
            if (tablero.isArray()) {
                for (JsonNode fila : tablero) {
                    if (destacadas >= 3) break;
                    if (!"Clase A (Alta rotación)".equals(valorJson(fila, "importancia_abc"))
                            || "Sin pedido requerido".equals(valorJson(fila, "pedido_sugerido"))
                            || !esDuracionCritica(valorJson(fila, "duracion_estimada"))) continue;
                    String linea = valorJson(fila, "categoria") + " (" + valorJson(fila, "sucursal")
                            + "): " + valorJson(fila, "duracion_estimada") + ", pedido "
                            + valorJson(fila, "pedido_sugerido");
                    web.append("\n• Prioridad Clase A: **").append(linea).append("**");
                    whatsapp.append("\n• *").append(linea).append("*");
                    destacadas++;
                }
            }
        }
        return Map.of("decision_web", web.toString(), "mensaje_whatsapp", whatsapp.toString().trim());
    }

    private static boolean esDuracionCritica(String duracion) {
        try {
            String numero = duracion.replaceFirst("\\s+días?$", "")
                    .replace(".", "").replace(',', '.');
            return new BigDecimal(numero).compareTo(BigDecimal.valueOf(3)) < 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String valorJson(JsonNode objeto, String campo) {
        JsonNode valor = objeto.path(campo);
        return valor.isMissingNode() || valor.isNull() ? "sin dato" : valor.asText();
    }

    private static String normalizarTelefonoWhatsApp(String telefono) {
        if (telefono == null || !telefono.trim().matches("\\+?[0-9\\s().-]+")) {
            throw new IllegalArgumentException("Ingresa un número de WhatsApp válido con código de país");
        }
        String digitos = telefono.replaceAll("\\D", "");
        if (digitos.length() < 8 || digitos.length() > 15) {
            throw new IllegalArgumentException("El número de WhatsApp debe tener entre 8 y 15 dígitos");
        }
        return digitos;
    }

    private static String normalizarTelefonoWhatsAppCloud(String telefono) {
        if (telefono == null || telefono.isBlank()) {
            throw new IllegalArgumentException("Configura un teléfono de destino para WhatsApp");
        }
        String digitos = telefono.replaceAll("\\D", "");
        if (digitos.length() == 9 && digitos.startsWith("9")) digitos = "56" + digitos;
        if (digitos.length() < 8 || digitos.length() > 15) {
            throw new IllegalArgumentException("El teléfono debe tener entre 8 y 15 dígitos");
        }
        return digitos;
    }

    private static String obtenerEnvPreferido(String preferido, String alternativo) {
        String valor = obtenerEnv(preferido);
        return valor == null || valor.isBlank() ? obtenerEnv(alternativo) : valor;
    }

    private static String construirWaLink(String telefono, String mensaje) {
        return "https://wa.me/" + telefono + "?text="
                + URLEncoder.encode(mensaje, StandardCharsets.UTF_8);
    }

    private static void enviarWhatsAppCloud(String telefono, String mensaje)
            throws IOException, InterruptedException {
        String phoneNumberId = obtenerEnv("WHATSAPP_PHONE_NUMBER_ID");
        String token = obtenerEnv("WHATSAPP_TOKEN");
        enviarWhatsAppCloud(telefono, mensaje, phoneNumberId, token);
    }

    private static void enviarWhatsAppCloud(String telefono, String mensaje, String phoneNumberId, String token)
            throws IOException, InterruptedException {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", telefono,
                "type", "text",
                "text", Map.of("body", mensaje)
        );
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "https://graph.facebook.com/v21.0/" + URLEncoder.encode(phoneNumberId, StandardCharsets.UTF_8)
                                + "/messages"))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                .build();
        HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("WhatsApp Cloud API HTTP " + response.statusCode() + ": " + response.body());
        }
    }

    private static List<MetricaReposicion> sincronizarMetricasReposicion(
            PrediccionDAO dao, Integer tiendaIdFiltro) {
        List<MetricaReposicion> metricas = dao.listarMetricasPriorizadas(tiendaIdFiltro);
        Map<String, BigDecimal> stockPorFamilia = new HashMap<>();
        dao.obtenerStockActivoPorCategoria().forEach((familia, stock) ->
                stockPorFamilia.merge(familiaCanonica(familia, 0), stock, BigDecimal::add));
        return metricas.stream().map(metrica -> {
            BigDecimal stockReal = stockPorFamilia.get(familiaCanonica(metrica.familia(), 0));
            BigDecimal stockBase = metrica.stockActualEstimado() == null
                    ? BigDecimal.ZERO : metrica.stockActualEstimado();
            BigDecimal stock = stockReal != null ? stockReal : stockBase;
            if (stock == null) stock = BigDecimal.ZERO;
            BigDecimal diasBase = metrica.diasHastaQuiebre() == null
                    ? BigDecimal.ZERO : metrica.diasHastaQuiebre();
            BigDecimal dias = stockReal == null
                    ? diasBase
                    : diasBase.multiply(stock).divide(stockBase.max(BigDecimal.ONE), 4, RoundingMode.HALF_UP);
            BigDecimal demandaDiaria = demandaDiariaEstimada(stock, dias);
            BigDecimal reserva = valorSeguro(metrica.stockMinimoDinamico()).max(BigDecimal.ZERO);
            BigDecimal puntoReorden = calcularPuntoReorden(metrica.familia(), reserva, demandaDiaria);
            BigDecimal reponer = calcularCantidadReponer(stock, puntoReorden);
            return new MetricaReposicion(
                    metrica.id(), metrica.tiendaId(),
                    limpiarNombreSucursal(metrica.tiendaNombre(), metrica.tiendaId()), metrica.familia(),
                    metrica.clasificacionAbc(), stock, reserva, puntoReorden,
                    reponer, dias, metrica.ventaPerdidaTotal(), metrica.diagnosticoRotacion(),
                    traducirAccionReposicion(metrica.accionSugerida()), dias.compareTo(new BigDecimal("2.0")) < 0
            );
        }).sorted(Comparator.comparing(MetricaReposicion::diasHastaQuiebre)
                .thenComparing(MetricaReposicion::clasificacionAbc, Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    private static Map<String, Object> calcularSerieTemporal(
            String familia, int tiendaId, LocalDate fechaCorte, LocalDate hoy) {
        LocalDate corteModelo = fechaCorte.equals(hoy) ? hoy.minusDays(1) : fechaCorte;
        LocalDate inicioVentana = corteModelo.minusDays(60);
        LocalDate finVentana = corteModelo.plusDays(28);
        LocalDate inicioConsulta = inicioVentana.minusDays(400);
        LocalDate finDatosReales = finVentana.isBefore(hoy.minusDays(1)) ? finVentana : hoy.minusDays(1);
        Map<LocalDate, PuntoPrediccion> datosKaggle = tablaDisponible("predicciones_demanda")
                ? consultarPrediccionesDemanda(familia, tiendaId, inicioConsulta, finVentana)
                : Map.of();
        Map<LocalDate, BigDecimal> ventasReales = new HashMap<>();
        datosKaggle.forEach((fecha, punto) -> {
            if (fecha.isBefore(hoy) && !fecha.isAfter(finDatosReales) && punto.ventaReal() != null) {
                ventasReales.put(fecha, punto.ventaReal());
            }
        });
        if ((tiendaId == 1 || tiendaId == 2) && fechaCorte.equals(hoy)) {
            alinearUltimaObservacionKaggleConAyer(ventasReales, hoy);
        }

        boolean integraVentasPos = tiendaId == 3;
        Map<LocalDate, BigDecimal> ventasPosGenerales = Map.of();
        LocalDate primerDiaPos = null;
        if (integraVentasPos) {
            Map<LocalDate, BigDecimal> ventasPosCategoria =
                    consultarVentasDiarias(familia, inicioConsulta, finDatosReales);
            ventasPosGenerales = consultarVentasDiarias(null, inicioConsulta, finDatosReales);
            ventasReales.clear();
            primerDiaPos = ventasPosGenerales.keySet().stream()
                    .min(LocalDate::compareTo).orElse(null);
            if (primerDiaPos != null) {
                for (LocalDate fecha = primerDiaPos; !fecha.isAfter(finDatosReales); fecha = fecha.plusDays(1)) {
                    ventasReales.put(fecha, ventasPosCategoria.getOrDefault(fecha, BigDecimal.ZERO));
                }
            }
        }

        LocalDate inicioTemporada = corteModelo.minusDays(60);
        Map<LocalDate, BigDecimal> datosEstacionales = new HashMap<>();
        Map<LocalDate, BigDecimal> serieParaIndices = integraVentasPos ? new HashMap<>() : ventasReales;
        if (integraVentasPos) {
            datosKaggle.forEach((fecha, punto) -> {
                if (!fecha.isAfter(corteModelo) && punto.ventaReal() != null) {
                    serieParaIndices.put(fecha, punto.ventaReal());
                }
            });
        }
        serieParaIndices.forEach((fecha, valor) -> {
            if (!fecha.isBefore(inicioTemporada) && !fecha.isAfter(corteModelo)) {
                datosEstacionales.put(fecha, valor);
            }
        });
        IndicesEstacionales indicesEstacionales = calcularIndicesEstacionales(datosEstacionales);

        LocalDate inicioPosPromedio = primerDiaPos == null || primerDiaPos.isBefore(inicioTemporada)
                ? inicioTemporada : primerDiaPos;
        BigDecimal promedioPosCategoria = promedioDiasCalendario(ventasReales, inicioPosPromedio, corteModelo);
        BigDecimal promedioPosGeneral = promedioDiasCalendario(ventasPosGenerales, inicioPosPromedio, corteModelo);
        long diasConVentaCategoria = ventasReales.entrySet().stream()
                .filter(entrada -> !entrada.getKey().isBefore(inicioTemporada)
                        && !entrada.getKey().isAfter(corteModelo)
                        && entrada.getValue().signum() > 0)
                .count();
        boolean usarFallbackPos = integraVentasPos && diasConVentaCategoria < 7;
        BigDecimal anclaDemanda = usarFallbackPos ? promedioPosGeneral : promedioPosCategoria;
        BigDecimal escalaPos = integraVentasPos && promedioPosCategoria.signum() > 0
                ? anclaDemanda.divide(promedioPosCategoria, 8, RoundingMode.HALF_UP)
                : BigDecimal.ONE;

        List<Map.Entry<LocalDate, BigDecimal>> observaciones = ventasReales.entrySet().stream()
                .filter(entrada -> !entrada.getKey().isAfter(corteModelo))
                .sorted(Map.Entry.comparingByKey())
                .toList();
        Map<LocalDate, BigDecimal> prediccionesHistoricas = new HashMap<>();
        Map<LocalDate, BigDecimal> baselineHistorico = new HashMap<>();
        BigDecimal nivel = null;
        BigDecimal tendencia = BigDecimal.ZERO;
        BigDecimal sumaEntrenamiento = BigDecimal.ZERO;
        int cantidadEntrenamiento = 0;
        LocalDate ultimaObservacion = null;
        BigDecimal alpha = new BigDecimal("0.25");
        BigDecimal beta = new BigDecimal("0.10");
        BigDecimal phi = new BigDecimal("0.85");
        for (Map.Entry<LocalDate, BigDecimal> observacion : observaciones) {
            LocalDate fecha = observacion.getKey();
            BigDecimal factor = factorEstacional(fecha, indicesEstacionales);
            BigDecimal realEscalado = observacion.getValue().multiply(escalaPos);
            BigDecimal realDesestacionalizado = realEscalado.divide(factor, 8, RoundingMode.HALF_UP);
            if (nivel != null) {
                int diasTranscurridos = Math.max(1, (int) ChronoUnit.DAYS.between(ultimaObservacion, fecha));
                BigDecimal nivelPredicho = proyectarNivel(nivel, tendencia, diasTranscurridos);
                prediccionesHistoricas.put(fecha, nivelPredicho.multiply(factor)
                        .setScale(2, RoundingMode.HALF_UP));
                if (cantidadEntrenamiento > 0) {
                    baselineHistorico.put(fecha, sumaEntrenamiento
                            .divide(BigDecimal.valueOf(cantidadEntrenamiento), 8, RoundingMode.HALF_UP)
                            .multiply(factor).setScale(2, RoundingMode.HALF_UP));
                }
                BigDecimal nivelSiguiente = alpha.multiply(realDesestacionalizado)
                        .add(BigDecimal.ONE.subtract(alpha).multiply(nivelPredicho));
                BigDecimal tendenciaDiaria = nivelSiguiente.subtract(nivel)
                        .divide(BigDecimal.valueOf(diasTranscurridos), 8, RoundingMode.HALF_UP);
                tendencia = beta.multiply(tendenciaDiaria)
                        .add(BigDecimal.ONE.subtract(beta).multiply(tendencia)
                                .multiply(BigDecimal.valueOf(Math.pow(phi.doubleValue(), diasTranscurridos))));
                nivel = nivelSiguiente;
            } else {
                nivel = realDesestacionalizado;
            }
            sumaEntrenamiento = sumaEntrenamiento.add(realDesestacionalizado);
            cantidadEntrenamiento++;
            ultimaObservacion = fecha;
        }

        boolean tieneModelo = nivel != null;
        if (integraVentasPos && usarFallbackPos && anclaDemanda.signum() > 0) {
            nivel = nivel == null ? anclaDemanda : nivel.max(anclaDemanda);
            tieneModelo = true;
        }
        BigDecimal promedioModelo = cantidadEntrenamiento == 0 ? anclaDemanda
                : sumaEntrenamiento.divide(BigDecimal.valueOf(cantidadEntrenamiento), 8, RoundingMode.HALF_UP);
        if (usarFallbackPos) promedioModelo = promedioModelo.max(anclaDemanda);
        if (tieneModelo && ultimaObservacion != null && ultimaObservacion.isBefore(corteModelo)) {
            int diasHastaCorte = (int) ChronoUnit.DAYS.between(ultimaObservacion, corteModelo);
            nivel = proyectarNivel(nivel, tendencia, diasHastaCorte);
            tendencia = tendencia.multiply(BigDecimal.valueOf(Math.pow(phi.doubleValue(), diasHastaCorte)));
        }

        Map<LocalDate, BigDecimal> prediccionesFuturas = new HashMap<>();
        Map<LocalDate, BigDecimal> baselineFuturo = new HashMap<>();
        Map<LocalDate, BigDecimal> limitesInferiores = new HashMap<>();
        Map<LocalDate, BigDecimal> limitesSuperiores = new HashMap<>();
        BigDecimal mediaEntrenamiento = promedioModelo;
        double coeficienteVariacion = calcularCoeficienteVariacion(observaciones, escalaPos);
        if (tieneModelo) {
            for (LocalDate fecha = corteModelo.plusDays(1); !fecha.isAfter(finVentana); fecha = fecha.plusDays(1)) {
                int horizonte = (int) ChronoUnit.DAYS.between(corteModelo, fecha);
                BigDecimal factor = factorEstacional(fecha, indicesEstacionales);
                BigDecimal base = proyectarNivel(nivel, tendencia, horizonte);
                BigDecimal prediccion = base.multiply(factor).max(BigDecimal.ZERO)
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal baseline = mediaEntrenamiento.multiply(factor).max(BigDecimal.ZERO)
                        .setScale(2, RoundingMode.HALF_UP);
                double margen = Math.max(0.08, coeficienteVariacion) * (1.0 + horizonte * 0.015);
                prediccionesFuturas.put(fecha, prediccion);
                baselineFuturo.put(fecha, baseline);
                limitesInferiores.put(fecha, BigDecimal.valueOf(prediccion.doubleValue() * (1.0 - margen))
                        .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
                limitesSuperiores.put(fecha, BigDecimal.valueOf(prediccion.doubleValue() * (1.0 + margen))
                        .setScale(2, RoundingMode.HALF_UP));
            }
        }

        boolean modoHoldOut = fechaCorte.isBefore(hoy);
        ResultadoValidacion resultadoValidacion = evaluarHoldOutWalkForward(ventasReales, hoy);
        int diasEvaluadosHoldOut = resultadoValidacion.diasEvaluados();
        BigDecimal aciertoIA = resultadoValidacion.precisionIA();
        BigDecimal aciertoBaseline = resultadoValidacion.precisionBaseline();
        BigDecimal sumaVentasObservadasHistoricas = BigDecimal.ZERO;
        int diasHistoricosObservados = 0;
        for (LocalDate fecha = inicioVentana; !fecha.isAfter(corteModelo); fecha = fecha.plusDays(1)) {
            BigDecimal ventaReal = ventasReales.get(fecha);
            if (ventaReal == null) continue;
            sumaVentasObservadasHistoricas = sumaVentasObservadasHistoricas.add(ventaReal.max(BigDecimal.ZERO));
            diasHistoricosObservados++;
        }
        BigDecimal promedioHistoricoGrafico = diasHistoricosObservados == 0 ? null
                : sumaVentasObservadasHistoricas.divide(
                        BigDecimal.valueOf(diasHistoricosObservados), 2, RoundingMode.HALF_UP);

        List<PuntoPrediccion> puntos = new ArrayList<>();
        for (LocalDate fecha = inicioVentana; !fecha.isAfter(finVentana); fecha = fecha.plusDays(1)) {
            boolean esPronostico = fecha.isAfter(corteModelo);
            BigDecimal real = ventasReales.get(fecha);
            BigDecimal prediccion = esPronostico ? prediccionesFuturas.get(fecha) : null;
            BigDecimal baseline = esPronostico ? baselineFuturo.get(fecha)
                    : promedioModelo.multiply(factorEstacional(fecha, indicesEstacionales))
                            .setScale(2, RoundingMode.HALF_UP);
            puntos.add(new PuntoPrediccion(fecha, esPronostico ? "PRONOSTICO" : "HISTORICO",
                    real, prediccion, limitesInferiores.get(fecha), limitesSuperiores.get(fecha),
                    baseline, aciertoIA, aciertoBaseline));
        }
        boolean serieDisponible = !puntos.isEmpty();
        Map<String, Object> respuesta = new LinkedHashMap<>();
        respuesta.put("puntos", puntos);
        respuesta.put("tiendaId", tiendaId);
        respuesta.put("familia", traducirFamilia(familia));
        respuesta.put("ventasPosIntegradas", integraVentasPos);
        respuesta.put("fallbackPromedioPosGeneral", usarFallbackPos);
        respuesta.put("modoHoldOut", modoHoldOut);
        respuesta.put("diasEvaluadosHoldOut", diasEvaluadosHoldOut);
        respuesta.put("metricaPrecision", "WAPE");
        respuesta.put("aciertoIA", aciertoIA);
        respuesta.put("aciertoBaseline", aciertoBaseline);
        respuesta.put("serieDisponible", serieDisponible);
        respuesta.put("promedioHistoricoGrafico", promedioHistoricoGrafico);
        return respuesta;
    }

    private static void alinearUltimaObservacionKaggleConAyer(
            Map<LocalDate, BigDecimal> ventasReales, LocalDate hoy) {
        LocalDate ultimoDiaHistorico = ventasReales.keySet().stream()
                .filter(fecha -> fecha.isBefore(hoy))
                .max(LocalDate::compareTo)
                .orElse(null);
        if (ultimoDiaHistorico == null || !ultimoDiaHistorico.isBefore(hoy.minusDays(1))) return;
        long desplazamiento = ChronoUnit.DAYS.between(ultimoDiaHistorico, hoy.minusDays(1));
        Map<LocalDate, BigDecimal> fechasAlineadas = new HashMap<>();
        ventasReales.forEach((fecha, venta) -> fechasAlineadas.put(fecha.plusDays(desplazamiento), venta));
        ventasReales.clear();
        ventasReales.putAll(fechasAlineadas);
    }

    private static ResultadoValidacion evaluarHoldOutWalkForward(
            Map<LocalDate, BigDecimal> ventas, LocalDate hoy) {
        List<Map.Entry<LocalDate, BigDecimal>> observaciones = ventas.entrySet().stream()
                .filter(entrada -> entrada.getValue() != null && entrada.getKey().isBefore(hoy))
                .sorted(Map.Entry.comparingByKey())
                .toList();
        int inicioHoldOut = Math.max(0, observaciones.size() - 14);
        BigDecimal errorIA = BigDecimal.ZERO;
        BigDecimal errorBaseline = BigDecimal.ZERO;
        BigDecimal sumaReales = BigDecimal.ZERO;
        int diasEvaluados = 0;
        for (int indice = inicioHoldOut; indice < observaciones.size(); indice++) {
            Map.Entry<LocalDate, BigDecimal> objetivo = observaciones.get(indice);
            LocalDate fecha = objetivo.getKey();
            List<Map.Entry<LocalDate, BigDecimal>> historia = observaciones.subList(0, indice);
            BigDecimal prediccionIA = pronosticarHoltSemanal(historia, fecha);
            BigDecimal prediccionBaseline = calcularSma14(historia, fecha);
            if (prediccionIA == null || prediccionBaseline == null) continue;
            BigDecimal real = objetivo.getValue().max(BigDecimal.ZERO);
            errorIA = errorIA.add(real.subtract(prediccionIA).abs());
            errorBaseline = errorBaseline.add(real.subtract(prediccionBaseline).abs());
            sumaReales = sumaReales.add(real);
            diasEvaluados++;
        }
        return new ResultadoValidacion(
                calcularPrecisionWape(errorIA, sumaReales),
                calcularPrecisionWape(errorBaseline, sumaReales),
                diasEvaluados);
    }

    private static BigDecimal calcularSma14(
            List<Map.Entry<LocalDate, BigDecimal>> historia, LocalDate fechaObjetivo) {
        LocalDate inicio = fechaObjetivo.minusDays(14);
        BigDecimal suma = BigDecimal.ZERO;
        int diasObservados = 0;
        for (Map.Entry<LocalDate, BigDecimal> observacion : historia) {
            if (!observacion.getKey().isBefore(inicio) && observacion.getKey().isBefore(fechaObjetivo)) {
                suma = suma.add(observacion.getValue());
                diasObservados++;
            }
        }
        return diasObservados == 0 ? null
                : suma.divide(BigDecimal.valueOf(diasObservados), 8, RoundingMode.HALF_UP);
    }

    private static BigDecimal pronosticarHoltSemanal(
            List<Map.Entry<LocalDate, BigDecimal>> historia, LocalDate fechaObjetivo) {
        if (historia.isEmpty()) return null;
        Map<DayOfWeek, BigDecimal> sumaPorDia = new HashMap<>();
        Map<DayOfWeek, Integer> conteoPorDia = new HashMap<>();
        BigDecimal sumaHistorica = BigDecimal.ZERO;
        for (Map.Entry<LocalDate, BigDecimal> observacion : historia) {
            BigDecimal real = observacion.getValue().max(BigDecimal.ZERO);
            sumaHistorica = sumaHistorica.add(real);
            sumaPorDia.merge(observacion.getKey().getDayOfWeek(), real, BigDecimal::add);
            conteoPorDia.merge(observacion.getKey().getDayOfWeek(), 1, Integer::sum);
        }
        BigDecimal promedioHistorico = sumaHistorica.divide(
                BigDecimal.valueOf(historia.size()), 8, RoundingMode.HALF_UP);
        Map<DayOfWeek, Double> indicesSemanales = new HashMap<>();
        double sumaIndices = 0.0;
        for (DayOfWeek dia : DayOfWeek.values()) {
            int conteo = conteoPorDia.getOrDefault(dia, 0);
            double indice = promedioHistorico.signum() > 0 && conteo > 0
                    ? sumaPorDia.get(dia).divide(BigDecimal.valueOf(conteo), 8, RoundingMode.HALF_UP)
                            .divide(promedioHistorico, 8, RoundingMode.HALF_UP).doubleValue()
                    : 1.0;
            if (conteo > 0) indice = regularizarIndice(indice, conteo);
            indicesSemanales.put(dia, indice);
            sumaIndices += indice;
        }
        double promedioIndices = sumaIndices / DayOfWeek.values().length;
        indicesSemanales.replaceAll((dia, indice) -> indice / promedioIndices);

        BigDecimal nivel = null;
        BigDecimal tendencia = BigDecimal.ZERO;
        LocalDate ultimaFecha = null;
        BigDecimal alpha = new BigDecimal("0.25");
        BigDecimal beta = new BigDecimal("0.10");
        BigDecimal phi = new BigDecimal("0.85");
        for (Map.Entry<LocalDate, BigDecimal> observacion : historia) {
            LocalDate fecha = observacion.getKey();
            BigDecimal indiceSemanal = BigDecimal.valueOf(
                    indicesSemanales.getOrDefault(fecha.getDayOfWeek(), 1.0));
            BigDecimal demandaDesestacionalizada = observacion.getValue().max(BigDecimal.ZERO)
                    .divide(indiceSemanal, 8, RoundingMode.HALF_UP);
            if (nivel == null) {
                nivel = demandaDesestacionalizada;
            } else {
                int diasTranscurridos = Math.max(1,
                        (int) ChronoUnit.DAYS.between(ultimaFecha, fecha));
                BigDecimal nivelPronosticado = proyectarNivel(nivel, tendencia, diasTranscurridos);
                BigDecimal nivelSiguiente = alpha.multiply(demandaDesestacionalizada)
                        .add(BigDecimal.ONE.subtract(alpha).multiply(nivelPronosticado));
                BigDecimal tendenciaDiaria = nivelSiguiente.subtract(nivel)
                        .divide(BigDecimal.valueOf(diasTranscurridos), 8, RoundingMode.HALF_UP);
                tendencia = beta.multiply(tendenciaDiaria)
                        .add(BigDecimal.ONE.subtract(beta).multiply(tendencia)
                                .multiply(BigDecimal.valueOf(Math.pow(phi.doubleValue(), diasTranscurridos))));
                nivel = nivelSiguiente;
            }
            ultimaFecha = fecha;
        }
        int horizonte = Math.max(1, (int) ChronoUnit.DAYS.between(ultimaFecha, fechaObjetivo));
        BigDecimal nivelPronosticado = proyectarNivel(nivel, tendencia, horizonte);
        return nivelPronosticado.multiply(BigDecimal.valueOf(
                indicesSemanales.getOrDefault(fechaObjetivo.getDayOfWeek(), 1.0)))
                .max(BigDecimal.ZERO).setScale(8, RoundingMode.HALF_UP);
    }

    private static BigDecimal promedioDiasCalendario(
            Map<LocalDate, BigDecimal> ventas, LocalDate desde, LocalDate hasta) {
        if (ventas.isEmpty() || desde.isAfter(hasta)) return BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        for (LocalDate fecha = desde; !fecha.isAfter(hasta); fecha = fecha.plusDays(1)) {
            total = total.add(ventas.getOrDefault(fecha, BigDecimal.ZERO));
        }
        return total.divide(BigDecimal.valueOf(ChronoUnit.DAYS.between(desde, hasta) + 1),
                8, RoundingMode.HALF_UP);
    }

    private static IndicesEstacionales calcularIndicesEstacionales(Map<LocalDate, BigDecimal> valores) {
        if (valores.isEmpty()) return new IndicesEstacionales(Map.of(), Map.of());
        BigDecimal media = promedio(new ArrayList<>(valores.values()));
        if (media.signum() <= 0) return new IndicesEstacionales(Map.of(), Map.of());
        Map<DayOfWeek, BigDecimal> sumasDia = new HashMap<>();
        Map<DayOfWeek, Integer> conteosDia = new HashMap<>();
        Map<Integer, BigDecimal> sumasMes = new HashMap<>();
        Map<Integer, Integer> conteosMes = new HashMap<>();
        valores.forEach((fecha, valor) -> {
            sumasDia.merge(fecha.getDayOfWeek(), valor, BigDecimal::add);
            conteosDia.merge(fecha.getDayOfWeek(), 1, Integer::sum);
            sumasMes.merge(fecha.getMonthValue(), valor, BigDecimal::add);
            conteosMes.merge(fecha.getMonthValue(), 1, Integer::sum);
        });
        Map<DayOfWeek, Double> porDia = new HashMap<>();
        sumasDia.forEach((dia, suma) -> porDia.put(dia, regularizarIndice(suma
                .divide(BigDecimal.valueOf(conteosDia.get(dia)), 8, RoundingMode.HALF_UP)
                .divide(media, 8, RoundingMode.HALF_UP).doubleValue(), conteosDia.get(dia))));
        Map<Integer, Double> porMes = new HashMap<>();
        sumasMes.forEach((mes, suma) -> porMes.put(mes, regularizarIndice(suma
                .divide(BigDecimal.valueOf(conteosMes.get(mes)), 8, RoundingMode.HALF_UP)
                .divide(media, 8, RoundingMode.HALF_UP).doubleValue(), conteosMes.get(mes))));
        return new IndicesEstacionales(porDia, porMes);
    }

    private static double regularizarIndice(double indice, int observaciones) {
        double peso = observaciones / (observaciones + 10.0);
        return limitarIndice(1.0 + (indice - 1.0) * peso);
    }

    private static double limitarIndice(double indice) {
        return Math.max(0.5, Math.min(1.8, indice));
    }

    private static BigDecimal factorEstacional(LocalDate fecha, IndicesEstacionales indices) {
        return BigDecimal.valueOf(indices.porDia().getOrDefault(fecha.getDayOfWeek(), 1.0)
                * indices.porMes().getOrDefault(fecha.getMonthValue(), 1.0));
    }

    private static BigDecimal proyectarNivel(BigDecimal nivel, BigDecimal tendencia, int horizonte) {
        if (nivel == null) return BigDecimal.ZERO;
        double dias = Math.max(0, horizonte);
        double pendienteAmortiguada = tendencia.doubleValue()
                * (1.0 - Math.pow(0.85, dias)) / (1.0 - 0.85);
        return BigDecimal.valueOf(Math.max(0.0, nivel.doubleValue() + pendienteAmortiguada));
    }

    private static double calcularCoeficienteVariacion(
            List<Map.Entry<LocalDate, BigDecimal>> observaciones, BigDecimal escala) {
        List<BigDecimal> valores = observaciones.stream()
                .map(Map.Entry::getValue)
                .map(valor -> valor.multiply(escala))
                .toList();
        BigDecimal media = promedio(valores);
        if (media.signum() <= 0) return 0.0;
        BigDecimal sumaCuadrados = BigDecimal.ZERO;
        for (BigDecimal valor : valores) {
            BigDecimal diferencia = valor.subtract(media);
            sumaCuadrados = sumaCuadrados.add(diferencia.multiply(diferencia));
        }
        double desviacion = Math.sqrt(sumaCuadrados
                .divide(BigDecimal.valueOf(valores.size()), 12, RoundingMode.HALF_UP).doubleValue());
        return desviacion / media.doubleValue();
    }

    private static BigDecimal calcularPrecisionWape(BigDecimal errorAbsoluto, BigDecimal ventasReales) {
        if (ventasReales == null || ventasReales.signum() <= 0) return null;
        return BigDecimal.ONE.subtract(valorSeguro(errorAbsoluto).divide(ventasReales, 8, RoundingMode.HALF_UP))
                .multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }

    private record IndicesEstacionales(
            Map<DayOfWeek, Double> porDia, Map<Integer, Double> porMes) {}

    private record ResultadoValidacion(
            BigDecimal precisionIA, BigDecimal precisionBaseline, int diasEvaluados) {}

    private static Map<String, Object> calcularSerieTemporalAnterior(
            String familia, int tiendaId, LocalDate fechaCorte, LocalDate hoy) {
        LocalDate corteModelo = fechaCorte.equals(hoy) ? hoy.minusDays(1) : fechaCorte;
        LocalDate inicioVentana = corteModelo.minusDays(60);
        LocalDate finVentana = corteModelo.plusDays(28);
        LocalDate inicioConsulta = inicioVentana.minusDays(400);
        Map<LocalDate, PuntoPrediccion> datosKaggle = tablaDisponible("predicciones_demanda")
                ? consultarPrediccionesDemanda(familia, tiendaId, inicioConsulta, finVentana)
                : Map.of();
        if (fechaCorte.equals(hoy)) {
            LocalDate ultimoDiaKaggle = datosKaggle.entrySet().stream()
                    .filter(entrada -> entrada.getValue().ventaReal() != null
                            && entrada.getKey().isBefore(hoy))
                    .map(Map.Entry::getKey).max(LocalDate::compareTo).orElse(null);
            if (ultimoDiaKaggle != null && ultimoDiaKaggle.isBefore(hoy.minusDays(1))) {
                long diasDesplazamiento = ChronoUnit.DAYS.between(ultimoDiaKaggle, hoy.minusDays(1));
                Map<LocalDate, PuntoPrediccion> datosAlineados = new HashMap<>();
                datosKaggle.forEach((fecha, punto) -> {
                    LocalDate fechaAlineada = fecha.plusDays(diasDesplazamiento);
                    datosAlineados.put(fechaAlineada, new PuntoPrediccion(
                            fechaAlineada, punto.tipoDato(), punto.ventaReal(), punto.prediccionProphet(),
                            punto.limiteInferior(), punto.limiteSuperior(), punto.prediccionBaseline(),
                            punto.mapeProphet(), punto.mapeBaseline()));
                });
                datosKaggle = datosAlineados;
            }
        }
        Map<LocalDate, BigDecimal> ventasReales = new HashMap<>();
        datosKaggle.forEach((fecha, punto) -> {
            if (punto.ventaReal() != null && fecha.isBefore(hoy)) ventasReales.put(fecha, punto.ventaReal());
        });
        boolean integraVentasPos = tiendaId == 3;
        if (integraVentasPos) {
            ventasReales.putAll(consultarVentasDiarias(familia, inicioConsulta, hoy.minusDays(1)));
        }
        LocalDate inicioVentanaHistorica = corteModelo.minusDays(60);
        BigDecimal promedioHistorico = promedio(ventasReales.entrySet().stream()
                .filter(entrada -> !entrada.getKey().isBefore(inicioVentanaHistorica)
                        && !entrada.getKey().isAfter(corteModelo)
                        && entrada.getValue() != null
                        && entrada.getValue().signum() >= 0)
                .map(Map.Entry::getValue)
                .toList());
        LocalDate inicioEntrenamiento = datosKaggle.keySet().stream()
                .filter(fecha -> !fecha.isAfter(corteModelo)).min(LocalDate::compareTo)
                .orElseGet(() -> ventasReales.keySet().stream().filter(fecha -> !fecha.isAfter(corteModelo))
                        .min(LocalDate::compareTo).orElse(corteModelo));

        List<LocalDate> fechasEntrenamiento = new ArrayList<>();
        List<BigDecimal> realesEntrenamiento = new ArrayList<>();
        Map<YearMonth, BigDecimal> ventasPorMes = new HashMap<>();
        Map<YearMonth, Integer> diasPorMes = new HashMap<>();
        BigDecimal sumaEntrenamiento = BigDecimal.ZERO;
        int diasEntrenamiento = 0;
        for (LocalDate fecha = inicioEntrenamiento; !fecha.isAfter(corteModelo); fecha = fecha.plusDays(1)) {
            BigDecimal real = ventasReales.getOrDefault(fecha, BigDecimal.ZERO);
            fechasEntrenamiento.add(fecha);
            realesEntrenamiento.add(real);
            YearMonth mes = YearMonth.from(fecha);
            ventasPorMes.merge(mes, real, BigDecimal::add);
            diasPorMes.merge(mes, 1, Integer::sum);
            sumaEntrenamiento = sumaEntrenamiento.add(real);
            diasEntrenamiento++;
        }

        BigDecimal promedioGeneral = diasEntrenamiento == 0 ? BigDecimal.ZERO
                : sumaEntrenamiento.divide(BigDecimal.valueOf(diasEntrenamiento), 8, RoundingMode.HALF_UP);
        Map<Integer, Double> indicesMesEmpiricos = new HashMap<>();
        if (promedioGeneral.signum() > 0) {
            Map<Integer, BigDecimal> sumasMes = new HashMap<>();
            Map<Integer, Integer> conteosMes = new HashMap<>();
            for (Map.Entry<YearMonth, BigDecimal> entrada : ventasPorMes.entrySet()) {
                int mes = entrada.getKey().getMonthValue();
                BigDecimal promedioMes = entrada.getValue().divide(
                        BigDecimal.valueOf(diasPorMes.get(entrada.getKey())), 8, RoundingMode.HALF_UP);
                sumasMes.merge(mes, promedioMes, BigDecimal::add);
                conteosMes.merge(mes, 1, Integer::sum);
            }
            sumasMes.forEach((mes, suma) -> {
                double indice = suma.divide(BigDecimal.valueOf(conteosMes.get(mes)), 8, RoundingMode.HALF_UP)
                        .divide(promedioGeneral, 8, RoundingMode.HALF_UP).doubleValue();
                if (ventasPorMes.size() < 12) indice = 0.7 * indice + 0.3;
                indicesMesEmpiricos.put(mes, indice);
            });
        }

        Map<LocalDate, Double> factoresCalendario = new HashMap<>();
        Map<DayOfWeek, BigDecimal> sumasDowDesestacionalizadas = new HashMap<>();
        Map<DayOfWeek, Integer> conteosDow = new HashMap<>();
        for (int i = 0; i < fechasEntrenamiento.size(); i++) {
            LocalDate fecha = fechasEntrenamiento.get(i);
            Map<String, Double> factores = obtenerFactoresCalendario(fecha, familia, indicesMesEmpiricos);
            double calendario = factores.values().stream().mapToDouble(Double::doubleValue).reduce(1.0, (a, b) -> a * b);
            factoresCalendario.put(fecha, calendario);
            BigDecimal desestacionalizada = realesEntrenamiento.get(i)
                    .divide(BigDecimal.valueOf(calendario), 8, RoundingMode.HALF_UP);
            sumasDowDesestacionalizadas.merge(fecha.getDayOfWeek(), desestacionalizada, BigDecimal::add);
            conteosDow.merge(fecha.getDayOfWeek(), 1, Integer::sum);
        }

        Map<DayOfWeek, Double> indiceDow = new HashMap<>();
        BigDecimal promedioDesestacionalizado = BigDecimal.ZERO;
        for (DayOfWeek dia : DayOfWeek.values()) {
            BigDecimal suma = sumasDowDesestacionalizadas.getOrDefault(dia, BigDecimal.ZERO);
            int conteo = conteosDow.getOrDefault(dia, 0);
            if (conteo > 0) promedioDesestacionalizado = promedioDesestacionalizado.add(
                    suma.divide(BigDecimal.valueOf(conteo), 8, RoundingMode.HALF_UP));
        }
        promedioDesestacionalizado = promedioDesestacionalizado.divide(BigDecimal.valueOf(7), 8, RoundingMode.HALF_UP);
        double sumaIndicesDow = 0;
        for (DayOfWeek dia : DayOfWeek.values()) {
            int conteo = conteosDow.getOrDefault(dia, 0);
            double indice = promedioDesestacionalizado.signum() > 0 && conteo > 0
                    ? sumasDowDesestacionalizadas.get(dia).divide(BigDecimal.valueOf(conteo),
                            8, RoundingMode.HALF_UP).divide(promedioDesestacionalizado,
                            8, RoundingMode.HALF_UP).doubleValue()
                    : 1.0;
            indiceDow.put(dia, indice);
            sumaIndicesDow += indice;
        }
        double normalizadorDow = sumaIndicesDow / 7.0;
        indiceDow.replaceAll((dia, indice) -> indice / normalizadorDow);

        List<BigDecimal> demandaBase = new ArrayList<>(fechasEntrenamiento.size());
        List<BigDecimal> demandasPositivas = new ArrayList<>();
        for (int i = 0; i < fechasEntrenamiento.size(); i++) {
            LocalDate fecha = fechasEntrenamiento.get(i);
            double divisor = indiceDow.getOrDefault(fecha.getDayOfWeek(), 1.0)
                    * factoresCalendario.getOrDefault(fecha, 1.0);
            BigDecimal base = realesEntrenamiento.get(i).divide(BigDecimal.valueOf(divisor),
                    8, RoundingMode.HALF_UP);
            demandaBase.add(base);
            if (base.signum() > 0) demandasPositivas.add(base);
        }
        BigDecimal mediana = mediana(demandasPositivas);
        BigDecimal mediaBase = promedio(demandaBase);
        BigDecimal sumaCuadrados = BigDecimal.ZERO;
        for (BigDecimal base : demandaBase) {
            BigDecimal diferencia = base.subtract(mediaBase);
            sumaCuadrados = sumaCuadrados.add(diferencia.multiply(diferencia));
        }
        BigDecimal desviacionBase = demandaBase.isEmpty() ? BigDecimal.ZERO
                : BigDecimal.valueOf(Math.sqrt(sumaCuadrados.divide(
                        BigDecimal.valueOf(demandaBase.size()), 12, RoundingMode.HALF_UP).doubleValue()));
        BigDecimal limiteSuperiorAnomalia = mediaBase.add(desviacionBase.multiply(new BigDecimal("2.5")));
        List<BigDecimal> demandaLimpia = demandaBase.stream().map(base ->
                (mediana.signum() > 0 && base.compareTo(mediana.multiply(new BigDecimal("0.35"))) < 0)
                        || base.compareTo(limiteSuperiorAnomalia) > 0 ? mediana : base
        ).toList();

        int primerosDias = Math.min(7, demandaLimpia.size());
        BigDecimal nivel = primerosDias == 0 ? BigDecimal.ZERO
                : promedio(demandaLimpia.subList(0, primerosDias));
        BigDecimal tendencia = BigDecimal.ZERO;
        List<BigDecimal> nivelesHistoricos = new ArrayList<>(demandaLimpia.size());
        BigDecimal alpha = new BigDecimal("0.25");
        BigDecimal beta = new BigDecimal("0.10");
        BigDecimal phi = new BigDecimal("0.85");
        for (int i = 0; i < primerosDias; i++) nivelesHistoricos.add(nivel);
        for (int i = primerosDias; i < demandaLimpia.size(); i++) {
            BigDecimal demanda = demandaLimpia.get(i);
            BigDecimal nivelAnterior = nivel;
            BigDecimal nivelPronosticado = nivel.add(phi.multiply(tendencia));
            nivelesHistoricos.add(nivelPronosticado);
            BigDecimal nivelSiguiente = alpha.multiply(demanda)
                    .add(new BigDecimal("0.75").multiply(nivelPronosticado));
            tendencia = beta.multiply(nivelSiguiente.subtract(nivelAnterior))
                    .add(new BigDecimal("0.90").multiply(phi.multiply(tendencia)));
            nivel = nivelSiguiente;
        }

        BigDecimal mediaResiduos = promedio(demandaLimpia);
        BigDecimal sumaResiduosCuadrados = BigDecimal.ZERO;
        for (BigDecimal demanda : demandaLimpia) {
            BigDecimal diferencia = demanda.subtract(mediaResiduos);
            sumaResiduosCuadrados = sumaResiduosCuadrados.add(diferencia.multiply(diferencia));
        }
        double stdDevD = demandaLimpia.isEmpty() ? 0 : Math.sqrt(sumaResiduosCuadrados
                .divide(BigDecimal.valueOf(demandaLimpia.size()), 12, RoundingMode.HALF_UP).doubleValue());
        double cv = mediaResiduos.signum() > 0 ? stdDevD / mediaResiduos.doubleValue() : 0;
        BigDecimal nivelCorte = nivel;
        BigDecimal tendenciaCorte = tendencia;

        Map<LocalDate, BigDecimal> predicciones = new HashMap<>();
        Map<LocalDate, BigDecimal> prediccionesBaseline = new HashMap<>();
        List<PuntoPrediccion> serie = new ArrayList<>();
        for (LocalDate fecha = inicioVentana; !fecha.isAfter(finVentana); fecha = fecha.plusDays(1)) {
            BigDecimal basePredicha;
            if (!fecha.isAfter(corteModelo)) {
                int indice = (int) ChronoUnit.DAYS.between(inicioEntrenamiento, fecha);
                if (indice < 0 || indice >= nivelesHistoricos.size()) continue;
                basePredicha = nivelesHistoricos.get(indice);
            } else {
                int horizonte = (int) java.time.temporal.ChronoUnit.DAYS.between(corteModelo, fecha);
                double dampedSlope = tendenciaCorte.doubleValue()
                        * (1.0 - Math.pow(0.85, horizonte)) / (1.0 - 0.85);
                basePredicha = BigDecimal.valueOf(Math.max(0.0, nivelCorte.doubleValue() + dampedSlope));
            }
            Map<String, Double> factores = obtenerFactoresCalendario(fecha, familia, indicesMesEmpiricos);
            double calendario = factores.values().stream().mapToDouble(Double::doubleValue).reduce(1.0, (a, b) -> a * b);
            BigDecimal estacionalidadDia = BigDecimal.valueOf(indiceDow.getOrDefault(fecha.getDayOfWeek(), 1.0) * calendario);
            BigDecimal prediccionCalculada = basePredicha.multiply(estacionalidadDia)
                    .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            PuntoPrediccion kaggle = datosKaggle.get(fecha);
            boolean usarModeloReentrenado = fechaCorte.isBefore(hoy) && fecha.isAfter(corteModelo);
            BigDecimal prediccion = !usarModeloReentrenado && kaggle != null && kaggle.prediccionProphet() != null
                    ? kaggle.prediccionProphet() : prediccionCalculada;
            BigDecimal baseline = promedioHistorico.setScale(2, RoundingMode.HALF_UP);
            predicciones.put(fecha, prediccion);
            prediccionesBaseline.put(fecha, baseline);

            BigDecimal limiteInferior = kaggle == null ? null : kaggle.limiteInferior();
            BigDecimal limiteSuperior = kaggle == null ? null : kaggle.limiteSuperior();
            BigDecimal ventaReal;
            String tipoDato;
            if (!fecha.isAfter(corteModelo)) {
                tipoDato = "HISTORICO";
                ventaReal = ventasReales.get(fecha);
            } else {
                tipoDato = "PRONOSTICO";
                ventaReal = fecha.isAfter(hoy.minusDays(1)) ? null : ventasReales.get(fecha);
                if (usarModeloReentrenado || limiteInferior == null || limiteSuperior == null) {
                    int horizonte = (int) ChronoUnit.DAYS.between(corteModelo, fecha);
                    double margen = Math.max(0.08, cv) * (1.0 + horizonte * 0.015);
                    limiteInferior = BigDecimal.valueOf(prediccion.doubleValue() * (1.0 - margen))
                            .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
                    limiteSuperior = BigDecimal.valueOf(prediccion.doubleValue() * (1.0 + margen))
                            .setScale(2, RoundingMode.HALF_UP);
                }
            }
            serie.add(new PuntoPrediccion(fecha, tipoDato, ventaReal, prediccion,
                    limiteInferior, limiteSuperior, baseline, null, null));
        }

        boolean modoHoldOut = fechaCorte.isBefore(hoy);
        BigDecimal sumaErrorProphet = BigDecimal.ZERO;
        BigDecimal sumaErrorBaseline = BigDecimal.ZERO;
        int diasEvaluadosHoldOut = 0;
        int diasEvaluados = 0;
        LocalDate inicioEvaluacion = modoHoldOut ? fechaCorte.plusDays(1) : hoy.minusDays(14);
        LocalDate finEvaluacion = modoHoldOut
                ? (fechaCorte.plusDays(28).isBefore(hoy) ? fechaCorte.plusDays(28) : hoy)
                : hoy.minusDays(1);
        for (LocalDate fecha = inicioEvaluacion; !fecha.isAfter(finEvaluacion); fecha = fecha.plusDays(1)) {
            BigDecimal real = ventasReales.get(fecha);
            if (real == null) continue;
            BigDecimal prediccion = predicciones.get(fecha);
            BigDecimal baseline = prediccionesBaseline.get(fecha);
            if (prediccion == null || baseline == null) continue;
            BigDecimal errorProphet = calcularSMAPE(real, prediccion);
            BigDecimal errorBaseline = calcularSMAPE(real, baseline);
            if (errorProphet == null || errorBaseline == null) continue;
            sumaErrorProphet = sumaErrorProphet.add(errorProphet);
            sumaErrorBaseline = sumaErrorBaseline.add(errorBaseline);
            diasEvaluados++;
            if (modoHoldOut) diasEvaluadosHoldOut++;
        }

        BigDecimal sMapeIA = diasEvaluados == 0 ? null
                : sumaErrorProphet.divide(BigDecimal.valueOf(diasEvaluados), 2, RoundingMode.HALF_UP);
        BigDecimal sMapeBaseline = diasEvaluados == 0 ? null
                : sumaErrorBaseline.divide(BigDecimal.valueOf(diasEvaluados), 2, RoundingMode.HALF_UP);
        BigDecimal aciertoIA = sMapeIA == null ? null : BigDecimal.valueOf(100)
                .subtract(sMapeIA).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal aciertoBaseline = sMapeBaseline == null ? null : BigDecimal.valueOf(100)
                .subtract(sMapeBaseline).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        List<PuntoPrediccion> puntosConMetricas = serie.stream().map(punto -> new PuntoPrediccion(
                punto.fecha(), punto.tipoDato(), punto.ventaReal(), punto.prediccionProphet(),
                punto.limiteInferior(), punto.limiteSuperior(), punto.prediccionBaseline(),
                sMapeIA, sMapeBaseline
        )).toList();
        Map<String, Object> respuesta = new LinkedHashMap<>();
        respuesta.put("puntos", puntosConMetricas);
        respuesta.put("tiendaId", tiendaId);
        respuesta.put("familia", traducirFamilia(familia));
        respuesta.put("ventasPosIntegradas", integraVentasPos);
        respuesta.put("modoHoldOut", modoHoldOut);
        respuesta.put("diasEvaluadosHoldOut", diasEvaluadosHoldOut);
        respuesta.put("aciertoIA", aciertoIA);
        respuesta.put("aciertoBaseline", aciertoBaseline);
        return respuesta;
    }

    private static Map<LocalDate, PuntoPrediccion> consultarPrediccionesDemanda(
            String familia, int tiendaId, LocalDate desde, LocalDate hasta) {
        String sql = """
                SELECT fecha, venta_real, prediccion_prophet, limite_inferior,
                       limite_superior, prediccion_baseline
                FROM predicciones_demanda
                WHERE tienda_id = ? AND UPPER(TRIM(familia)) = ?
                  AND fecha >= ? AND fecha <= ?
                  AND fecha < (CURRENT_TIMESTAMP AT TIME ZONE 'America/Santiago')::date
                ORDER BY fecha
                """;
        Map<LocalDate, PuntoPrediccion> predicciones = new HashMap<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, tiendaId);
            sentencia.setString(2, normalizarFamilia(familia));
            sentencia.setObject(3, desde);
            sentencia.setObject(4, hasta);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    LocalDate fecha = resultado.getDate("fecha").toLocalDate();
                    predicciones.put(fecha, new PuntoPrediccion(
                            fecha, fecha.isAfter(LocalDate.now(ZoneId.of("America/Santiago")))
                                    ? "PRONOSTICO" : "HISTORICO",
                            resultado.getBigDecimal("venta_real"),
                            resultado.getBigDecimal("prediccion_prophet"),
                            resultado.getBigDecimal("limite_inferior"),
                            resultado.getBigDecimal("limite_superior"),
                            resultado.getBigDecimal("prediccion_baseline"), null, null
                    ));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al consultar predicciones históricas de Kaggle: " + e.getMessage(), e);
        }
        return predicciones;
    }

    private static BigDecimal promedio(List<BigDecimal> valores) {
        return valores.isEmpty() ? BigDecimal.ZERO
                : valores.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(valores.size()), 8, RoundingMode.HALF_UP);
    }

    private static BigDecimal mediana(List<BigDecimal> valores) {
        if (valores.isEmpty()) return BigDecimal.ZERO;
        List<BigDecimal> ordenados = valores.stream().sorted().toList();
        int centro = ordenados.size() / 2;
        return ordenados.size() % 2 == 0
                ? ordenados.get(centro - 1).add(ordenados.get(centro))
                        .divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP)
                : ordenados.get(centro);
    }

    private static Map<LocalDate, BigDecimal> consultarVentasDiarias(String familia, LocalDate desde, LocalDate hasta) {
        Map<LocalDate, BigDecimal> ventas = new HashMap<>();
        String sql = """
                SELECT c.id_categoria, c.nombre AS nombre_categoria,
                       (v.fecha AT TIME ZONE 'America/Santiago')::date AS fecha,
                       SUM(dv.cantidad) AS unidades_vendidas
                FROM venta v
                JOIN detalle_venta dv ON v.id_venta = dv.id_venta
                JOIN producto p ON dv.id_producto = p.id_producto
                LEFT JOIN categoria c ON p.id_categoria = c.id_categoria
                WHERE (v.fecha AT TIME ZONE 'America/Santiago')::date >= ?
                  AND (v.fecha AT TIME ZONE 'America/Santiago')::date <= ?
                  AND (v.fecha AT TIME ZONE 'America/Santiago')::date
                        < (CURRENT_TIMESTAMP AT TIME ZONE 'America/Santiago')::date
                GROUP BY c.id_categoria, c.nombre, (v.fecha AT TIME ZONE 'America/Santiago')::date
                ORDER BY fecha
                """;
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setObject(1, desde);
            sentencia.setObject(2, hasta);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    if (familia == null || coincideCategoria(resultado.getString("nombre_categoria"), familia,
                            resultado.getInt("id_categoria"))) {
                        ventas.merge(resultado.getDate("fecha").toLocalDate(),
                                resultado.getBigDecimal("unidades_vendidas"), BigDecimal::add);
                    }
                }
            }
            return ventas;
        } catch (SQLException e) {
            throw new RuntimeException("Error al consultar ventas diarias: " + e.getMessage(), e);
        }
    }

    private static List<MetricaReposicion> obtenerMetricasInteligencia(
            PrediccionDAO dao, Integer tiendaIdFiltro) {
        return obtenerMetricasInteligencia(dao, tiendaIdFiltro, null);
    }

    private static List<MetricaReposicion> obtenerMetricasInteligencia(
            PrediccionDAO dao, Integer tiendaIdFiltro, Map<String, BigDecimal> preciosPromedioCategoria) {
        Map<String, ActividadVentaFamilia> actividad = consultarActividadVentasFamilia(
                LocalDate.now(ZoneId.of("America/Santiago")).minusDays(29),
                LocalDate.now(ZoneId.of("America/Santiago")));
        if (preciosPromedioCategoria != null) {
            actividad.forEach((familia, venta) ->
                    preciosPromedioCategoria.put(normalizarFamilia(familia), venta.precioPromedio));
        }
        boolean hayMetricasKaggle = tablaDisponible("metricas_reposicion");
        List<MetricaReposicion> metricas;
        if (!hayMetricasKaggle) {
            metricas = calcularMetricasLocales(tiendaIdFiltro);
        } else if (actividad.isEmpty()) {
            List<MetricaReposicion> cargadas = dao.listarMetricasPriorizadas(tiendaIdFiltro);
            if (cargadas.isEmpty()) {
                metricas = calcularMetricasLocales(tiendaIdFiltro);
            } else {
                metricas = new ArrayList<>(cargadas.stream()
                        .map(Main::normalizarSucursalMetrica).toList());
                if (tiendaIdFiltro == null || tiendaIdFiltro == 3) {
                    List<MetricaReposicion> locales = sincronizarMetricasReposicion(dao, 3);
                    if (locales.isEmpty()) locales = calcularMetricasLocales(3);
                    metricas.removeIf(metrica -> metrica.tiendaId() == 3);
                    metricas.addAll(locales);
                }
            }
        } else {
            List<MetricaReposicion> locales = sincronizarMetricasReposicion(dao, 3);
            List<MetricaReposicion> kaggle = dao.listarMetricasPriorizadas(null).stream()
                    .filter(metrica -> metrica.tiendaId() != 3)
                    .map(Main::normalizarSucursalMetrica).toList();
            metricas = new ArrayList<>(locales);
            metricas.addAll(kaggle);
            if (tiendaIdFiltro != null) {
                metricas = metricas.stream().filter(metrica -> metrica.tiendaId() == tiendaIdFiltro).toList();
            }
            if (metricas.isEmpty()) metricas = calcularMetricasLocales(tiendaIdFiltro);
        }
        Map<String, BigDecimal> stockPorFamilia = new HashMap<>();
        dao.obtenerStockActivoPorCategoria().forEach((familia, stock) ->
                stockPorFamilia.merge(familiaCanonica(familia, 0), valorSeguro(stock), BigDecimal::add));

        return metricas.stream().map(metrica -> {
            if (metrica.tiendaId() != 3) return metrica;
            ActividadVentaFamilia venta = actividad.get(normalizarFamilia(metrica.familia()));
            BigDecimal demandaDiaria = venta != null && venta.unidades.signum() > 0
                    ? venta.unidades.divide(BigDecimal.valueOf(30), 8, RoundingMode.HALF_UP)
                    : demandaDiariaEstimada(metrica.stockActualEstimado(), metrica.diasHastaQuiebre());
            BigDecimal stock = stockPorFamilia.getOrDefault(
                    familiaCanonica(metrica.familia(), 0), BigDecimal.ZERO).max(BigDecimal.ZERO);
            BigDecimal dias = demandaDiaria.signum() > 0
                    ? stock.divide(demandaDiaria, 4, RoundingMode.HALF_UP) : BigDecimal.valueOf(999);
            BigDecimal reserva = valorSeguro(metrica.stockMinimoDinamico()).max(BigDecimal.ZERO);
            BigDecimal puntoReorden = calcularPuntoReorden(metrica.familia(), reserva, demandaDiaria);
            BigDecimal unidadesReponer = calcularCantidadReponer(stock, puntoReorden);
            BigDecimal perdida = venta != null && venta.unidades.signum() > 0
                    ? demandaDiaria.subtract(stock).max(BigDecimal.ZERO)
                            .multiply(venta.precioPromedio).setScale(0, RoundingMode.HALF_UP)
                    : metrica.ventaPerdidaTotal();
            return new MetricaReposicion(
                    metrica.id(), metrica.tiendaId(), limpiarNombreSucursal(metrica.tiendaNombre(), metrica.tiendaId()),
                    metrica.familia(), metrica.clasificacionAbc(), stock, reserva,
                    puntoReorden, unidadesReponer, dias, perdida, metrica.diagnosticoRotacion(),
                    metrica.accionSugerida(), dias.compareTo(new BigDecimal("2.0")) < 0
            );
        }).map(Main::enriquecerDiagnosticoReposicion)
                .sorted(Comparator.comparing(MetricaReposicion::diasHastaQuiebre)
                .thenComparing(MetricaReposicion::clasificacionAbc, Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    private static MetricaReposicion enriquecerDiagnosticoReposicion(MetricaReposicion metrica) {
        String estado = estadoReposicion(metrica);
        String diagnostico = diagnosticoReposicion(metrica);
        BigDecimal cantidad = estado.equals("STOCK_CRITICO")
                ? valorSeguro(metrica.cantidadReponer()).max(BigDecimal.ZERO) : BigDecimal.ZERO;
        return new MetricaReposicion(
                metrica.id(), metrica.tiendaId(), metrica.tiendaNombre(), metrica.familia(),
                metrica.clasificacionAbc(),
                metrica.stockActualEstimado(), metrica.stockMinimoDinamico(), metrica.puntoReorden(),
                cantidad, metrica.diasHastaQuiebre(), metrica.ventaPerdidaTotal(),
                estado.equals("VENTA_LENTA") ? "NO_SE_QUIERE" : metrica.diagnosticoRotacion(),
                diagnostico, metrica.ocultarEnOnline()
        );
    }

    private static MetricaReposicion normalizarSucursalMetrica(MetricaReposicion metrica) {
        BigDecimal stock = valorSeguro(metrica.stockActualEstimado()).max(BigDecimal.ZERO);
        BigDecimal reserva = valorSeguro(metrica.stockMinimoDinamico()).max(BigDecimal.ZERO);
        BigDecimal dias = metrica.diasHastaQuiebre();
        BigDecimal demandaDiaria = demandaDiariaEstimada(stock, dias);
        BigDecimal puntoReorden = calcularPuntoReorden(metrica.familia(), reserva, demandaDiaria);
        BigDecimal cantidadReponer = calcularCantidadReponer(stock, puntoReorden);
        return new MetricaReposicion(
                metrica.id(), metrica.tiendaId(), limpiarNombreSucursal(metrica.tiendaNombre(), metrica.tiendaId()),
                metrica.familia(), metrica.clasificacionAbc(), stock,
                reserva, puntoReorden, cantidadReponer,
                dias, metrica.ventaPerdidaTotal(), metrica.diagnosticoRotacion(),
                traducirAccionReposicion(metrica.accionSugerida()), metrica.ocultarEnOnline()
        );
    }

    private static BigDecimal demandaDiariaEstimada(BigDecimal stock, BigDecimal diasHastaQuiebre) {
        if (diasHastaQuiebre != null && diasHastaQuiebre.signum() > 0
                && stock != null && stock.signum() > 0) {
            return stock.divide(diasHastaQuiebre, 8, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal calcularPuntoReorden(
            String familia, BigDecimal reservaMinima, BigDecimal demandaDiaria) {
        BigDecimal reserva = valorSeguro(reservaMinima).max(BigDecimal.ZERO);
        int plazoDias = obtenerLeadTimeDias(familia, null);
        BigDecimal calculado = reserva.add(valorSeguro(demandaDiaria).max(BigDecimal.ZERO)
                .multiply(BigDecimal.valueOf(plazoDias)));
        return calculado.max(reserva.add(BigDecimal.ONE)).setScale(0, RoundingMode.CEILING);
    }

    private static int obtenerLeadTimeDias(String familia, Integer leadTimeInformado) {
        if (leadTimeInformado != null && leadTimeInformado > 0) return leadTimeInformado;
        return switch (normalizarFamilia(familia)) {
            case "DAIRY", "PRODUCE", "POULTRY", "BREAD/BAKERY" -> 1;
            default -> 2;
        };
    }

    private static BigDecimal calcularCantidadReponer(BigDecimal stock, BigDecimal puntoReorden) {
        return valorSeguro(puntoReorden).subtract(valorSeguro(stock))
                .max(BigDecimal.ZERO).setScale(0, RoundingMode.CEILING);
    }

    private static String estadoReposicion(MetricaReposicion metrica) {
        if (valorSeguro(metrica.stockActualEstimado())
                .compareTo(valorSeguro(metrica.puntoReorden())) <= 0) {
            return "STOCK_CRITICO";
        }
        if ("C".equalsIgnoreCase(metrica.clasificacionAbc())
                && metrica.diasHastaQuiebre() != null
                && metrica.diasHastaQuiebre().compareTo(BigDecimal.valueOf(14)) > 0) {
            return "VENTA_LENTA";
        }
        return "NORMAL";
    }

    private static String diagnosticoReposicion(MetricaReposicion metrica) {
        return switch (estadoReposicion(metrica)) {
            case "STOCK_CRITICO" -> "Stock crítico: se agota en "
                    + formatearDias(metrica.diasHastaQuiebre());
            case "VENTA_LENTA" -> "Mercadería de venta lenta: conviene lanzar oferta para recuperar caja";
            default -> "Mantener nivel de stock";
        };
    }

    private static BigDecimal cantidadPedidoReposicion(MetricaReposicion metrica) {
        return estadoReposicion(metrica).equals("STOCK_CRITICO")
                ? valorSeguro(metrica.cantidadReponer()).max(BigDecimal.ZERO) : BigDecimal.ZERO;
    }

    private static Map<String, Object> calcularResumenInteligencia(PrediccionDAO dao, Integer tiendaIdFiltro) {
        Map<String, BigDecimal> preciosPromedioCategoria = new HashMap<>();
        List<MetricaReposicion> metricas = obtenerMetricasInteligencia(
                dao, tiendaIdFiltro, preciosPromedioCategoria);
        List<Map<String, Object>> criticos = new ArrayList<>();
        List<Map<String, Object>> pedido = new ArrayList<>();
        List<Map<String, Object>> perdidas = new ArrayList<>();
        List<Map<String, Object>> bloqueados = new ArrayList<>();
        BigDecimal totalPedido = BigDecimal.ZERO;
        BigDecimal totalPerdidas = BigDecimal.ZERO;

        for (MetricaReposicion metrica : metricas) {
            Map<String, Object> detalle = detalleMetricaInteligencia(metrica);
            BigDecimal unidades = redondearEntero(cantidadPedidoReposicion(metrica));
            boolean critica = esCriticaReposicion(metrica);
            BigDecimal precioPromedio = preciosPromedioCategoria.get(normalizarFamilia(metrica.familia()));
            BigDecimal perdidaEstimada = critica && precioPromedio != null
                    ? valorSeguro(metrica.puntoReorden())
                            .subtract(valorSeguro(metrica.stockActualEstimado()))
                            .max(BigDecimal.ZERO)
                            .multiply(precioPromedio)
                            .setScale(0, RoundingMode.HALF_UP)
                    : null;
            if (critica) {
                criticos.add(detalle);
                if (perdidaEstimada == null) {
                    perdidaEstimada = redondearEntero(metrica.ventaPerdidaTotal());
                }
                Map<String, Object> detallePerdida = new LinkedHashMap<>(detalle);
                detallePerdida.put("precioPromedioDisponible", perdidaEstimada.signum() >= 0);
                detallePerdida.put("ventaPerdidaTotal", perdidaEstimada);
                perdidas.add(detallePerdida);
                totalPerdidas = totalPerdidas.add(perdidaEstimada);
            }
            if (unidades.signum() > 0) {
                pedido.add(detalle);
                totalPedido = totalPedido.add(unidades);
            }
            if (metrica.ocultarEnOnline()) bloqueados.add(detalle);
        }

        Map<String, Object> resumen = new LinkedHashMap<>();
        resumen.put("productosPorAgotarse", criticos.size());
        resumen.put("pedidoSugeridoTotal", totalPedido);
        resumen.put("ventasPerdidas", totalPerdidas);
        resumen.put("familiasProtegidas", bloqueados.size());
        resumen.put("detalleCriticos", criticos);
        resumen.put("detallePedido", pedido);
        resumen.put("detallePerdidas", perdidas);
        resumen.put("detalleBloqueados", bloqueados);
        return resumen;
    }

    private static Map<String, Object> detalleMetricaInteligencia(MetricaReposicion metrica) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("id", metrica.id());
        detalle.put("tiendaId", metrica.tiendaId());
        detalle.put("sucursal", limpiarNombreSucursal(metrica.tiendaNombre(), metrica.tiendaId()));
        detalle.put("familia", traducirFamilia(metrica.familia()));
        detalle.put("codigoFamilia", normalizarFamilia(metrica.familia()));
        detalle.put("clasificacionAbc", metrica.clasificacionAbc());
        detalle.put("estadoReposicion", estadoReposicion(metrica));
        detalle.put("diagnosticoSistema", diagnosticoReposicion(metrica));
        detalle.put("recomendacionComercial", estadoReposicion(metrica).equals("VENTA_LENTA")
                ? "Lanzar oferta para recuperar caja y mejorar visibilidad web"
                : estadoReposicion(metrica).equals("STOCK_CRITICO")
                    ? "Reponer según la cantidad sugerida y priorizar el riesgo de quiebre"
                    : "Mantener nivel de stock");
        detalle.put("stockActual", metrica.stockActualEstimado());
        detalle.put("puntoReorden", metrica.puntoReorden());
        detalle.put("cantidadReponer", redondearEntero(cantidadPedidoReposicion(metrica)));
        detalle.put("diasHastaQuiebre", metrica.diasHastaQuiebre());
        detalle.put("ventaPerdidaTotal", redondearEntero(metrica.ventaPerdidaTotal()));
        detalle.put("ocultarEnOnline", metrica.ocultarEnOnline());
        return detalle;
    }

    private static BigDecimal redondearEntero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor.setScale(0, RoundingMode.HALF_UP);
    }

    private static List<MetricaReposicion> calcularMetricasLocales(Integer tiendaIdFiltro) {
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Santiago"));
        String sql = """
                WITH ventas AS (
                    SELECT p.id_categoria, SUM(dv.cantidad) AS unidades
                    FROM venta v
                    JOIN detalle_venta dv ON dv.id_venta = v.id_venta
                    JOIN producto p ON p.id_producto = dv.id_producto
                    WHERE (v.fecha AT TIME ZONE 'America/Santiago')::date BETWEEN ? AND ?
                    GROUP BY p.id_categoria
                )
                SELECT c.id_categoria, c.nombre, SUM(p.stock) AS stock,
                       SUM(p.stock_minimo) AS stock_minimo, AVG(p.precio_venta) AS precio_promedio,
                       COALESCE(MAX(ventas.unidades), 0) AS unidades
                FROM producto p
                JOIN categoria c ON c.id_categoria = p.id_categoria
                LEFT JOIN ventas ON ventas.id_categoria = c.id_categoria
                WHERE p.activo = TRUE
                GROUP BY c.id_categoria, c.nombre
                ORDER BY c.nombre
                """;
        List<MetricaReposicion> resultadoMetricas = new ArrayList<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setObject(1, hoy.minusDays(29));
            sentencia.setObject(2, hoy);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    int categoriaId = resultado.getInt("id_categoria");
                    String familia = familiaCanonica(resultado.getString("nombre"), categoriaId);
                    BigDecimal stock = resultado.getBigDecimal("stock");
                    BigDecimal minimo = resultado.getBigDecimal("stock_minimo");
                    BigDecimal precioPromedio = resultado.getBigDecimal("precio_promedio");
                    if (stock == null) stock = BigDecimal.ZERO;
                    if (minimo == null) minimo = BigDecimal.ZERO;
                    if (precioPromedio == null) precioPromedio = BigDecimal.ZERO;
                    BigDecimal demanda = resultado.getBigDecimal("unidades")
                            .divide(BigDecimal.valueOf(30), 8, RoundingMode.HALF_UP);
                    BigDecimal dias = demanda.signum() > 0
                            ? stock.divide(demanda, 4, RoundingMode.HALF_UP) : BigDecimal.valueOf(999);
                    BigDecimal puntoReorden = calcularPuntoReorden(familia, minimo, demanda);
                    BigDecimal reposicion = calcularCantidadReponer(stock, puntoReorden);
                    BigDecimal perdida = demanda.subtract(stock).max(BigDecimal.ZERO)
                            .multiply(precioPromedio)
                            .setScale(0, RoundingMode.HALF_UP);
                    resultadoMetricas.add(new MetricaReposicion(
                            -categoriaId, 3, limpiarNombreSucursal(null, 3), familia, "C",
                            stock, minimo, puntoReorden,
                            reposicion, dias, perdida, "ROTACION_LOCAL", "",
                            dias.compareTo(BigDecimal.valueOf(2)) < 0
                    ));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al calcular métricas desde el inventario y ventas locales: " + e.getMessage(), e);
        }
        return clasificarMetricasABC(resultadoMetricas.stream()
                .filter(metrica -> tiendaIdFiltro == null || metrica.tiendaId() == tiendaIdFiltro)
                .toList());
    }

    private static List<MetricaReposicion> clasificarMetricasABC(List<MetricaReposicion> metricas) {
        Map<Integer, List<MetricaReposicion>> porSucursal = metricas.stream()
                .collect(Collectors.groupingBy(MetricaReposicion::tiendaId));
        List<MetricaReposicion> clasificadas = new ArrayList<>();
        porSucursal.values().forEach(metricasSucursal -> {
            List<MetricaReposicion> ordenadas = metricasSucursal.stream()
                    .sorted(Comparator.comparing(
                            (MetricaReposicion metrica) -> demandaDiariaEstimada(
                                    metrica.stockActualEstimado(), metrica.diasHastaQuiebre()))
                            .reversed())
                    .toList();
            BigDecimal demandaTotal = ordenadas.stream()
                    .map(metrica -> demandaDiariaEstimada(metrica.stockActualEstimado(), metrica.diasHastaQuiebre()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal acumulada = BigDecimal.ZERO;
            for (MetricaReposicion metrica : ordenadas) {
                BigDecimal demanda = demandaDiariaEstimada(metrica.stockActualEstimado(), metrica.diasHastaQuiebre());
                String abc = metrica.clasificacionAbc();
                if (demandaTotal.signum() > 0) {
                    if (acumulada.compareTo(demandaTotal.multiply(new BigDecimal("0.80"))) < 0) abc = "A";
                    else if (acumulada.compareTo(demandaTotal.multiply(new BigDecimal("0.95"))) < 0) abc = "B";
                    else abc = "C";
                }
                acumulada = acumulada.add(demanda);
                clasificadas.add(new MetricaReposicion(
                        metrica.id(), metrica.tiendaId(), metrica.tiendaNombre(), metrica.familia(), abc,
                        metrica.stockActualEstimado(), metrica.stockMinimoDinamico(), metrica.puntoReorden(),
                        metrica.cantidadReponer(), metrica.diasHastaQuiebre(), metrica.ventaPerdidaTotal(),
                        metrica.diagnosticoRotacion(), metrica.accionSugerida(), metrica.ocultarEnOnline()));
            }
        });
        return clasificadas;
    }

    private static Map<String, ActividadVentaFamilia> consultarActividadVentasFamilia(
            LocalDate desde, LocalDate hasta) {
        String sql = """
                SELECT c.id_categoria, c.nombre AS categoria, SUM(dv.cantidad) AS unidades,
                       SUM(dv.cantidad * p.precio_venta) / NULLIF(SUM(dv.cantidad), 0) AS precio_promedio
                FROM venta v
                JOIN detalle_venta dv ON dv.id_venta = v.id_venta
                JOIN producto p ON p.id_producto = dv.id_producto
                LEFT JOIN categoria c ON c.id_categoria = p.id_categoria
                WHERE (v.fecha AT TIME ZONE 'America/Santiago')::date BETWEEN ? AND ?
                GROUP BY c.id_categoria, c.nombre
                """;
        Map<String, ActividadVentaFamilia> actividad = new HashMap<>();
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setObject(1, desde);
            sentencia.setObject(2, hasta);
            try (ResultSet resultado = sentencia.executeQuery()) {
                while (resultado.next()) {
                    String familia = familiaCanonica(resultado.getString("categoria"),
                            resultado.getInt("id_categoria"));
                    BigDecimal unidades = resultado.getBigDecimal("unidades");
                    BigDecimal precio = resultado.getBigDecimal("precio_promedio");
                    if (familia != null && unidades != null) {
                        BigDecimal precioSeguro = precio == null ? BigDecimal.ZERO : precio;
                        actividad.merge(familia, new ActividadVentaFamilia(unidades, precioSeguro),
                                (anterior, nueva) -> {
                                    BigDecimal totalUnidades = anterior.unidades.add(nueva.unidades);
                                    BigDecimal valorPromedio = totalUnidades.signum() > 0
                                            ? anterior.unidades.multiply(anterior.precioPromedio)
                                                .add(nueva.unidades.multiply(nueva.precioPromedio))
                                                .divide(totalUnidades, 8, RoundingMode.HALF_UP)
                                            : BigDecimal.ZERO;
                                    return new ActividadVentaFamilia(totalUnidades, valorPromedio);
                                });
                    }
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al consultar actividad reciente para Inteligencia: " + e.getMessage(), e);
        }
        return actividad;
    }

    private static boolean tablaDisponible(String tabla) {
        String sql = "SELECT to_regclass(?) IS NOT NULL";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setString(1, "public." + tabla);
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() && resultado.getBoolean(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al comprobar disponibilidad de " + tabla + ": " + e.getMessage(), e);
        }
    }

    private record ActividadVentaFamilia(BigDecimal unidades, BigDecimal precioPromedio) {}

    private static Map<String, Double> obtenerFactoresCalendario(
            LocalDate fecha, String familia, Map<Integer, Double> indicesMesEmpiricos) {
        int dia = fecha.getDayOfMonth();
        int mes = fecha.getMonthValue();
        String familiaCanonica = normalizarFamilia(familia);
        boolean bebidasAbarrotes = familiaCanonica.equals("BEVERAGES") || familiaCanonica.equals("GROCERY I");
        double factorLiquidez = ((dia <= 5) || (dia >= 15 && dia <= 18)) ? 1.15
                : dia >= 25 ? 0.93 : 1.0;
        double factorFeriado = 1.0;
        if (mes == 9 && dia >= 11 && dia <= 16) factorFeriado = 1.28;
        else if (mes == 9 && dia >= 17 && dia <= 19) factorFeriado = bebidasAbarrotes ? 1.45 : 1.15;
        else if (mes == 9 && dia >= 20 && dia <= 21) factorFeriado = 0.82;
        else if (mes == 12 && dia >= 15 && dia <= 23) factorFeriado = 1.35;
        else if (mes == 12 && dia >= 24) {
            factorFeriado = bebidasAbarrotes ? 1.45
                    : familiaCanonica.equals("DAIRY") ? 1.25 : 1.12;
        } else if (mes == 1 && dia <= 2) factorFeriado = 0.80;

        double factorMes = indicesMesEmpiricos.containsKey(mes)
                ? Math.max(0.75, Math.min(1.45, indicesMesEmpiricos.get(mes)))
                : 1.0;
        if (!indicesMesEmpiricos.containsKey(mes)) {
            if ((mes == 1 || mes == 2) && familiaCanonica.equals("BEVERAGES")) factorMes = 1.15;
            else if ((mes == 1 || mes == 2) && familiaCanonica.equals("GROCERY I")) factorMes = 0.95;
            else if ((mes == 6 || mes == 7) && familiaCanonica.equals("GROCERY I")) factorMes = 1.15;
            else if ((mes == 6 || mes == 7) && familiaCanonica.equals("DAIRY")) factorMes = 1.12;
            else if ((mes == 6 || mes == 7) && familiaCanonica.equals("BEVERAGES")) factorMes = 0.88;
        }
        return Map.of("factorLiquidez", factorLiquidez, "factorFeriado", factorFeriado, "factorMes", factorMes);
    }

    private static Map<String, Object> calcularAnalisisAnual(String familia, int tiendaId, LocalDate fechaCorte) {
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Santiago"));
        LocalDate corteHistorico = fechaCorte.equals(hoy) ? hoy.minusDays(1) : fechaCorte;
        LocalDate inicioAnual = corteHistorico.minusDays(365);
        LocalDate inicioConsulta = corteHistorico.minusYears(1).minusDays(29);
        if (inicioConsulta.isAfter(inicioAnual)) inicioConsulta = inicioAnual;
        Map<LocalDate, BigDecimal> ventas = new HashMap<>();
        boolean tienePrediccionesKaggle = tablaDisponible("predicciones_demanda");
        if (tienePrediccionesKaggle && tiendaId != 3) {
            consultarPrediccionesDemanda(familia, tiendaId, inicioConsulta, corteHistorico)
                    .forEach((fecha, punto) -> {
                        if (punto.ventaReal() != null && fecha.isBefore(hoy)) {
                            ventas.put(fecha, punto.ventaReal());
                        }
                    });
        }
        boolean integraVentasPos = tiendaId == 3;
        if (integraVentasPos) {
            Map<LocalDate, BigDecimal> ventasCategoria =
                    consultarVentasDiarias(familia, inicioConsulta, corteHistorico);
            Map<LocalDate, BigDecimal> ventasGenerales =
                    consultarVentasDiarias(null, inicioConsulta, corteHistorico);
            LocalDate primerDiaPos = ventasGenerales.keySet().stream()
                    .min(LocalDate::compareTo).orElse(null);
            if (primerDiaPos != null) {
                for (LocalDate fecha = primerDiaPos.isBefore(inicioAnual) ? inicioAnual : primerDiaPos;
                     !fecha.isAfter(corteHistorico); fecha = fecha.plusDays(1)) {
                    ventas.put(fecha, ventasCategoria.getOrDefault(fecha, BigDecimal.ZERO));
                }
            }
        }
        List<LocalDate> fechas = new ArrayList<>();
        List<BigDecimal> valores = new ArrayList<>();
        Map<DayOfWeek, BigDecimal> sumaDow = new HashMap<>();
        Map<DayOfWeek, Integer> conteoDow = new HashMap<>();
        Map<Integer, BigDecimal> sumaMes = new HashMap<>();
        Map<Integer, Integer> conteoMes = new HashMap<>();
        BigDecimal sumaAnual = BigDecimal.ZERO;
        int cantidadAnual = 0;
        for (LocalDate fecha = inicioAnual; !fecha.isAfter(corteHistorico); fecha = fecha.plusDays(1)) {
            BigDecimal venta = ventas.get(fecha);
            if (venta == null) continue;
            fechas.add(fecha);
            valores.add(venta);
            sumaDow.merge(fecha.getDayOfWeek(), venta, BigDecimal::add);
            conteoDow.merge(fecha.getDayOfWeek(), 1, Integer::sum);
            sumaMes.merge(fecha.getMonthValue(), venta, BigDecimal::add);
            conteoMes.merge(fecha.getMonthValue(), 1, Integer::sum);
            sumaAnual = sumaAnual.add(venta);
            cantidadAnual++;
        }

        BigDecimal sumaReciente = BigDecimal.ZERO;
        BigDecimal sumaAnioAnterior = BigDecimal.ZERO;
        int diasComparables = 0;
        for (int i = 0; i < 30; i++) {
            LocalDate fecha = corteHistorico.minusDays(i);
            BigDecimal ventaReciente = ventas.get(fecha);
            BigDecimal ventaAnterior = ventas.get(fecha.minusYears(1));
            if (ventaReciente == null || ventaAnterior == null) continue;
            sumaReciente = sumaReciente.add(ventaReciente);
            sumaAnioAnterior = sumaAnioAnterior.add(ventaAnterior);
            diasComparables++;
        }
        BigDecimal crecimientoYoY = diasComparables == 0 || sumaAnioAnterior.signum() == 0 ? null
                : sumaReciente.subtract(sumaAnioAnterior)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(sumaAnioAnterior, 2, RoundingMode.HALF_UP);

        BigDecimal promedioAnual = cantidadAnual == 0 ? BigDecimal.ZERO
                : sumaAnual.divide(BigDecimal.valueOf(cantidadAnual), 8, RoundingMode.HALF_UP);
        BigDecimal sumaCuadrados = BigDecimal.ZERO;
        for (BigDecimal valor : valores) {
            BigDecimal diferencia = valor.subtract(promedioAnual);
            sumaCuadrados = sumaCuadrados.add(diferencia.multiply(diferencia));
        }
        double desviacion = valores.isEmpty() ? 0 : Math.sqrt(sumaCuadrados
                .divide(BigDecimal.valueOf(valores.size()), 12, RoundingMode.HALF_UP).doubleValue());
        double coeficienteVariacion = promedioAnual.signum() > 0
                ? desviacion / promedioAnual.doubleValue() * 100.0 : 0.0;
        String clasificacionVolatilidad = coeficienteVariacion < 20 ? "Ventas muy parejas"
                : coeficienteVariacion <= 35 ? "Variación normal" : "Ventas muy variables";

        Map<DayOfWeek, BigDecimal> promediosDow = new HashMap<>();
        for (DayOfWeek dia : DayOfWeek.values()) {
            int conteo = conteoDow.getOrDefault(dia, 0);
            if (conteo > 0) promediosDow.put(dia, sumaDow.get(dia)
                    .divide(BigDecimal.valueOf(conteo), 8, RoundingMode.HALF_UP));
        }
        DayOfWeek mejorDia = promediosDow.entrySet().stream()
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(DayOfWeek.MONDAY);
        DayOfWeek peorDia = promediosDow.entrySet().stream()
                .min(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(DayOfWeek.MONDAY);
        String[] nombresDias = {"Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo"};
        double promedioGeneralDow = promediosDow.values().stream().mapToDouble(BigDecimal::doubleValue)
                .average().orElse(0);
        double indiceMejor = promedioGeneralDow > 0
                ? (promediosDow.getOrDefault(mejorDia, BigDecimal.ZERO).doubleValue() / promedioGeneralDow - 1) * 100 : 0;
        double indicePeor = promedioGeneralDow > 0
                ? (promediosDow.getOrDefault(peorDia, BigDecimal.ZERO).doubleValue() / promedioGeneralDow - 1) * 100 : 0;

        List<Map<String, Object>> desgloseMensual = new ArrayList<>();
        String[] nombresMeses = {"Ene", "Feb", "Mar", "Abr", "May", "Jun",
                "Jul", "Ago", "Sep", "Oct", "Nov", "Dic"};
        BigDecimal promedioDiarioMesPeak = null;
        BigDecimal promedioDiarioMesValle = null;
        int mesPeak = 1;
        int mesValle = 1;
        for (int mes = 1; mes <= 12; mes++) {
            int dias = conteoMes.getOrDefault(mes, 0);
            BigDecimal promedioMes = dias == 0 ? BigDecimal.ZERO
                    : sumaMes.get(mes).divide(BigDecimal.valueOf(dias), 6, RoundingMode.HALF_UP);
            BigDecimal indiceEstacional = promedioAnual.signum() == 0 ? BigDecimal.ZERO
                    : promedioMes.divide(promedioAnual, 4, RoundingMode.HALF_UP);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("mes", nombresMeses[mes - 1]);
            item.put("promedioDiario", promedioMes);
            item.put("indiceEstacional", indiceEstacional);
            desgloseMensual.add(item);
            if (dias > 0 && (promedioDiarioMesPeak == null || promedioMes.compareTo(promedioDiarioMesPeak) > 0)) {
                promedioDiarioMesPeak = promedioMes;
                mesPeak = mes;
            }
            if (dias > 0 && (promedioDiarioMesValle == null || promedioMes.compareTo(promedioDiarioMesValle) < 0)) {
                promedioDiarioMesValle = promedioMes;
                mesValle = mes;
            }
        }

        int diasQuiebreDetectados = 0;
        for (LocalDate fecha : fechas) {
            BigDecimal venta = ventas.getOrDefault(fecha, BigDecimal.ZERO);
            BigDecimal esperado = promediosDow.get(fecha.getDayOfWeek());
            if (esperado != null && esperado.signum() > 0
                    && venta.compareTo(esperado.multiply(new BigDecimal("0.35"))) < 0) {
                diasQuiebreDetectados++;
            }
        }

        Map<String, Object> respuesta = new LinkedHashMap<>();
        respuesta.put("familia", traducirFamilia(familia));
        respuesta.put("codigoFamilia", normalizarFamilia(familia));
        respuesta.put("tiendaId", tiendaId);
        respuesta.put("tienda", limpiarNombreSucursal(null, tiendaId));
        respuesta.put("ventasPosIntegradas", integraVentasPos);
        respuesta.put("crecimientoYoY", crecimientoYoY);
        respuesta.put("coeficienteVariacion", BigDecimal.valueOf(coeficienteVariacion)
                .setScale(2, RoundingMode.HALF_UP));
        respuesta.put("clasificacionVolatilidad", clasificacionVolatilidad);
        respuesta.put("mejorDiaSemana", String.format(Locale.ROOT, "%s (%+.0f%%)",
                nombresDias[mejorDia.getValue() - 1], indiceMejor));
        respuesta.put("mejorDiaIndice", BigDecimal.valueOf(indiceMejor).setScale(0, RoundingMode.HALF_UP));
        respuesta.put("peorDiaSemana", String.format(Locale.ROOT, "%s (%+.0f%%)",
                nombresDias[peorDia.getValue() - 1], indicePeor));
        respuesta.put("peorDiaIndice", BigDecimal.valueOf(indicePeor).setScale(0, RoundingMode.HALF_UP));
        respuesta.put("mesPeak", nombresMeses[mesPeak - 1]);
        respuesta.put("mesValle", nombresMeses[mesValle - 1]);
        respuesta.put("diasQuiebreDetectados", diasQuiebreDetectados);
        respuesta.put("desgloseMensual", desgloseMensual);
        return respuesta;
    }

    private static Map<String, Object> importarHistorial(ImportarHistorialRequest body, int idUsuario) {
        if (body == null || body.ventas == null || body.ventas.isEmpty()) {
            throw new IllegalArgumentException("Debes enviar al menos una fila válida para importar");
        }
        if (body.ventas.size() > 10000) {
            throw new IllegalArgumentException("El archivo supera el máximo de 10.000 filas por carga");
        }
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Santiago"));
        String sqlProductoCategoria = """
                SELECT id_producto FROM producto
                WHERE activo = TRUE AND id_categoria = ?
                ORDER BY id_producto LIMIT 1
                """;
        String sqlProductoCodigo = """
                SELECT id_producto FROM producto
                WHERE activo = TRUE AND UPPER(TRIM(codigo)) = UPPER(?)
                ORDER BY id_producto LIMIT 1
                """;
        String sqlVenta = """
                INSERT INTO venta (fecha, total, id_usuario, metodo_pago)
                VALUES (CAST(CAST(? AS date) AS timestamp) AT TIME ZONE 'America/Santiago',
                        ?, ?, 'IMPORTACION_EXCEL')
                RETURNING id_venta
                """;
        String sqlDetalle = """
                INSERT INTO detalle_venta (id_venta, id_producto, cantidad, precio_unitario, subtotal)
                VALUES (?, ?, ?, ?, ?)
                """;

        try (Connection conexion = ConexionBD.conectar()) {
            conexion.setAutoCommit(false);
            try (PreparedStatement productoCategoria = conexion.prepareStatement(sqlProductoCategoria);
                 PreparedStatement productoCodigo = conexion.prepareStatement(sqlProductoCodigo);
                 PreparedStatement insertarVenta = conexion.prepareStatement(sqlVenta);
                 PreparedStatement insertarDetalle = conexion.prepareStatement(sqlDetalle)) {
                for (VentaHistorialImportRequest fila : body.ventas) {
                    if (fila == null || fila.fecha == null || fila.fecha.isAfter(hoy)
                            || fila.cantidad <= 0 || fila.total == null || fila.total.signum() < 0
                            || fila.categoriaOCodigo == null || fila.categoriaOCodigo.isBlank()) {
                        throw new IllegalArgumentException(
                                "Cada fila requiere fecha no futura, categoría o código, cantidad positiva y total no negativo");
                    }

                    int idCategoria = idCategoriaImportada(fila.categoriaOCodigo);
                    int idProducto = buscarProductoImportado(
                            productoCategoria, productoCodigo, idCategoria, fila.categoriaOCodigo.trim());
                    BigDecimal precioUnitario = fila.total.divide(
                            BigDecimal.valueOf(fila.cantidad), 6, RoundingMode.HALF_UP);

                    insertarVenta.setObject(1, fila.fecha);
                    insertarVenta.setBigDecimal(2, fila.total);
                    insertarVenta.setInt(3, idUsuario);
                    int idVenta;
                    try (ResultSet resultado = insertarVenta.executeQuery()) {
                        if (!resultado.next()) throw new SQLException("No se obtuvo el identificador de la venta importada");
                        idVenta = resultado.getInt("id_venta");
                    }

                    insertarDetalle.setInt(1, idVenta);
                    insertarDetalle.setInt(2, idProducto);
                    insertarDetalle.setInt(3, fila.cantidad);
                    insertarDetalle.setBigDecimal(4, precioUnitario);
                    insertarDetalle.setBigDecimal(5, fila.total);
                    insertarDetalle.executeUpdate();
                }
                conexion.commit();
            } catch (SQLException | RuntimeException e) {
                try {
                    conexion.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al importar el historial de ventas: " + e.getMessage(), e);
        }
        return Map.of("ok", true, "filasImportadas", body.ventas.size(), "recargarIA", true);
    }

    private static int buscarProductoImportado(PreparedStatement productoCategoria,
                                                PreparedStatement productoCodigo,
                                                int idCategoria, String categoriaOCodigo) throws SQLException {
        if (idCategoria > 0) {
            productoCategoria.setInt(1, idCategoria);
            try (ResultSet resultado = productoCategoria.executeQuery()) {
                if (resultado.next()) return resultado.getInt("id_producto");
            }
            throw new IllegalArgumentException("No hay productos activos para la categoría " + categoriaOCodigo);
        }
        productoCodigo.setString(1, categoriaOCodigo);
        try (ResultSet resultado = productoCodigo.executeQuery()) {
            if (resultado.next()) return resultado.getInt("id_producto");
        }
        throw new IllegalArgumentException("No se encontró una categoría ni un código de producto para "
                + categoriaOCodigo);
    }

    private static int idCategoriaImportada(String categoriaOCodigo) {
        return switch (normalizarFamilia(categoriaOCodigo)) {
            case "BEVERAGES" -> 1;
            case "GROCERY I" -> 2;
            case "DAIRY" -> 3;
            case "CLEANING" -> 4;
            case "PERSONAL CARE" -> 5;
            default -> 0;
        };
    }

    private static BigDecimal calcularSMAPE(BigDecimal real, BigDecimal prediccion) {
        BigDecimal sumaAbsoluta = real.abs().add(prediccion.abs());
        if (sumaAbsoluta.compareTo(BigDecimal.ZERO) == 0) return null;
        return real.subtract(prediccion).abs()
                .multiply(BigDecimal.valueOf(200))
                .divide(sumaAbsoluta, 8, RoundingMode.HALF_UP);
    }

    private static boolean coincideCategoria(String nombreCategoriaBD, String familia, int idCategoria) {
        if (familia == null) return false;
        String familiaCanonica = normalizarFamilia(familia);
        if (nombreCategoriaBD == null) return false;
        String categoriaCanonica = familiaCanonica(nombreCategoriaBD, idCategoria);
        return categoriaCanonica.equals(familiaCanonica);
    }

    private static String familiaCanonica(String categoria, int idCategoria) {
        String normalizada = normalizarFamilia(categoria);
        if (esFamiliaKaggle(normalizada)) return normalizada;
        if (categoria == null || categoria.isBlank()) {
            return switch (idCategoria) {
                case 1 -> "BEVERAGES";
                case 2 -> "GROCERY I";
                case 3 -> "DAIRY";
                case 4 -> "CLEANING";
                case 5 -> "PERSONAL CARE";
                default -> "";
            };
        }
        String texto = java.text.Normalizer.normalize(categoria, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        if (texto.contains("lact") || texto.contains("leche") || texto.contains("queso") || texto.contains("yogur")) return "DAIRY";
        if (texto.contains("bebid") || texto.contains("jugo") || texto.contains("agua") || texto.contains("refresc")) return "BEVERAGES";
        if (texto.contains("abarr") || texto.contains("despens") || texto.contains("arroz") || texto.contains("fideo")) return "GROCERY I";
        if (texto.contains("limp") || texto.contains("aseo") || texto.contains("deterg")) return "CLEANING";
        if (texto.contains("personal") || texto.contains("cuidad") || texto.contains("higiene")) return "PERSONAL CARE";
        if (texto.contains("panader") || texto.contains("pasteler") || texto.contains("bakery")) return "BREAD/BAKERY";
        if (texto.contains("fruta") || texto.contains("verdura") || texto.contains("produce")) return "PRODUCE";
        if (texto.contains("carne") || texto.contains("ave") || texto.contains("pollo") || texto.contains("poultry")) return "POULTRY";
        if (texto.contains("hogar") || texto.contains("electrodom") || texto.contains("appliance")) return "HOME APPLIANCES";
        if (texto.contains("vestuario") || texto.contains("textil") || texto.contains("ropa") || texto.contains("ladieswear")) return "LADIESWEAR";
        return normalizada;
    }

    private static boolean esFamiliaKaggle(String familia) {
        return switch (familia) {
            case "GROCERY I", "BEVERAGES", "PRODUCE", "CLEANING", "DAIRY",
                    "BREAD/BAKERY", "PERSONAL CARE", "POULTRY", "HOME APPLIANCES", "LADIESWEAR" -> true;
            default -> false;
        };
    }

    private static String normalizarFamilia(String familia) {
        if (familia == null) return "";
        String normalizada = java.text.Normalizer.normalize(familia.trim().toUpperCase(Locale.ROOT),
                        java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('_', ' ')
                .replaceAll("\\s+", " ");
        return switch (normalizada) {
            case "DAIRY", "LACTEOS", "LACTEOS Y REFRIGERADOS", "LECHE", "QUESO", "QUESOS", "YOGUR" -> "DAIRY";
            case "BEVERAGES", "BEBIDA", "BEBIDAS", "JUGO", "JUGOS", "AGUA", "BEBIDAS Y JUGOS" -> "BEVERAGES";
            case "GROCERY I", "GROCERY", "ABARROTES", "DESPENSA", "ABARROTES Y DESPENSA" -> "GROCERY I";
            case "CLEANING", "LIMPIEZA", "ASEO", "DETERGENTE", "LIMPIEZA Y ASEO" -> "CLEANING";
            case "PERSONAL CARE", "CUIDADO PERSONAL", "HIGIENE PERSONAL" -> "PERSONAL CARE";
            case "PRODUCE", "FRUTA", "FRUTAS", "VERDURA", "VERDURAS", "FRUTAS Y VERDURAS" -> "PRODUCE";
            case "BREAD/BAKERY", "PANADERIA", "PASTELERIA", "PANADERIA Y PASTELERIA" -> "BREAD/BAKERY";
            case "POULTRY", "CARNE", "CARNES", "AVES", "POLLO", "CARNES Y AVES" -> "POULTRY";
            case "HOME APPLIANCES", "HOGAR", "ELECTRODOMESTICOS", "ARTICULOS DEL HOGAR" -> "HOME APPLIANCES";
            case "LADIESWEAR", "VESTUARIO", "TEXTIL", "ROPA", "VESTUARIO Y TEXTIL" -> "LADIESWEAR";
            default -> normalizada;
        };
    }

    // Clases auxiliares para recibir el carrito desde la web
    public static class VentaRequest {
        public int idUsuario;
        public ArrayList<DetalleVenta> detalles;
        public ArrayList<modelo.PagoVenta> pagos;
    }
    public static class ImportarHistorialRequest {
        public List<VentaHistorialImportRequest> ventas;
    }
    public static class VentaHistorialImportRequest {
        public LocalDate fecha;
        public String categoriaOCodigo;
        public int cantidad;
        public BigDecimal total;
    }
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public static class CompraRequest {
        public int idUsuario;
        public ArrayList<DetalleCompra> detalles;
        public String proveedorFactura;
    }
    public static class LoginRequest {
        public String correo;
        public String contrasena;
    }
    public static class CategoriaRequest {
        public String nombre;
    }
    public static class EstadoProductoRequest {
        public Boolean activo;
    }
    public static class AjusteInventarioRequest {
        public int idProducto;
        public int diferencia;
        public String referencia;
    }
    public static class SalidaInventarioRequest {
        public int idProducto;
        public int cantidad;
        public String tipo;
        public String referencia;
    }
    public static class UsuarioRequest {
        public String nombre;
        public String correo;
        public String contrasena;
        public String rol;
    }
    public static class RolUsuarioRequest {
        public String rol;
    }
    public static class EstadoUsuarioRequest {
        public Boolean activo;
    }
    public static class PasswordUsuarioRequest {
        public String password;
    }

    private static String normalizarPreguntaAsistente(String pregunta) {
        return pregunta.toLowerCase(Locale.ROOT)
                .replace('á', 'a').replace('é', 'e').replace('í', 'i')
                .replace('ó', 'o').replace('ú', 'u');
    }

    private static boolean contieneIntencion(String pregunta, String... palabrasClave) {
        String normalizada = normalizarPreguntaAsistente(pregunta);
        return java.util.Arrays.stream(palabrasClave).anyMatch(normalizada::contains);
    }

    private static boolean esConsultaGlobalAsistente(String pregunta) {
        return contieneIntencion(pregunta,
                "urgente", "reponer", "reposicion", "quiebre", "bloqueado", "web", "online",
                "omnicanal", "baja rotacion", "rotacion", "liquidar", "visibilidad", "promo");
    }

    private static String generarRespuestaRespaldo(
            String pregunta, List<MetricaReposicion> metricas, boolean consultaGlobal) {
        if (contieneIntencion(pregunta, "bloqueado", "web", "online", "omnicanal")) {
            return generarRespuestaProductosWeb(metricas);
        }
        if (contieneIntencion(pregunta, "baja rotacion", "rotacion", "liquidar", "visibilidad", "promo")) {
            return generarRespuestaBajaRotacion(metricas);
        }
        if (!consultaGlobal && !metricas.isEmpty()) {
            return generarRespuestaCategoria(metricas.get(0));
        }
        return generarRankingUrgencia(metricas);
    }

    private static String generarRespuestaProductosWeb(List<MetricaReposicion> metricas) {
        List<MetricaReposicion> pausadas = metricas.stream()
                .filter(MetricaReposicion::ocultarEnOnline)
                .toList();
        if (pausadas.isEmpty()) {
            return "**Productos pausados en Tienda Web (para proteger stock en local):**\n"
                    + "Todo el catálogo está activo en web.";
        }

        StringBuilder respuesta = new StringBuilder(
                "**Productos pausados en Tienda Web (para proteger stock en local):**\n");
        for (MetricaReposicion metrica : pausadas) {
            respuesta.append("• **").append(traducirFamiliaComercial(metrica.familia())).append("** — ")
                    .append(metrica.tiendaNombre()).append(": stock actual ")
                    .append(formatearCantidad(metrica.stockActualEstimado())).append(" unidades; cobertura ")
                    .append(formatearCantidad(metrica.diasHastaQuiebre())).append(" días. ")
                    .append("Se pausó en web por stock crítico para reservar unidades para la venta local.\n");
        }
        return respuesta.toString().trim();
    }

    private static String generarRespuestaBajaRotacion(List<MetricaReposicion> metricas) {
        List<MetricaReposicion> bajaRotacion = metricas.stream()
                .filter(metrica -> "NO_SE_CONOCE".equalsIgnoreCase(metrica.diagnosticoRotacion())
                        || "NO_SE_QUIERE".equalsIgnoreCase(metrica.diagnosticoRotacion()))
                .toList();
        StringBuilder respuesta = new StringBuilder("**Diagnóstico de productos de baja rotación:**\n");
        if (bajaRotacion.isEmpty()) {
            return respuesta.append("No se encontraron categorías que requieran activación o liquidación.").toString();
        }
        for (MetricaReposicion metrica : bajaRotacion) {
            boolean requiereActivacion = "NO_SE_CONOCE".equalsIgnoreCase(metrica.diagnosticoRotacion());
            respuesta.append("• **").append(traducirFamiliaComercial(metrica.familia())).append("** — ")
                    .append(metrica.tiendaNombre()).append(": ")
                    .append(requiereActivacion
                            ? "necesita más visibilidad; conviene ofrecer una promoción."
                            : "se vende poco; conviene lanzar una oferta para recuperar caja.")
                    .append(" Stock actual: ").append(formatearCantidad(metrica.stockActualEstimado()))
                    .append(" unidades.\n");
        }
        return respuesta.toString().trim();
    }

    private static String generarRespuestaCategoria(MetricaReposicion metrica) {
        String diagnostico = switch (metrica.diagnosticoRotacion() == null
                ? "" : metrica.diagnosticoRotacion().toUpperCase(Locale.ROOT)) {
            case "NO_SE_CONOCE" -> "Necesita más visibilidad; conviene ofrecer una promoción.";
            case "NO_SE_QUIERE" -> "Mercadería lenta: conviene lanzar oferta para recuperar caja.";
            case "ALTA_ROTACION" -> "Se vende rápido.";
            default -> "Sin diagnóstico disponible.";
        };
        return "**Resumen de " + traducirFamiliaComercial(metrica.familia()) + ":**\n"
                + "• **Tienda:** " + metrica.tiendaNombre() + ".\n"
                + "• **Stock actual:** " + formatearCantidad(metrica.stockActualEstimado())
                + " unidades; reserva mínima: " + formatearCantidad(metrica.stockMinimoDinamico()) + " unidades.\n"
                + "• **Cobertura:** " + formatearCantidad(metrica.diasHastaQuiebre()) + " días.\n"
                + "• **Pedido sugerido:** " + formatearCantidad(metrica.cantidadReponer()) + " unidades.\n"
                + "• **Diagnóstico:** " + diagnostico + "\n"
                + (metrica.ocultarEnOnline()
                        ? "• **Tienda Web:** pausada para proteger el stock local."
                        : "• **Tienda Web:** activa.");
    }

    private static String generarRankingUrgencia(List<MetricaReposicion> metricas) {
        List<MetricaReposicion> ordenadas = metricas.stream()
                .filter(metrica -> metrica.cantidadReponer() != null
                        && metrica.cantidadReponer().signum() > 0)
                .sorted(Comparator.comparing(
                        MetricaReposicion::diasHastaQuiebre,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (ordenadas.isEmpty()) {
            return "No hay pedidos urgentes sugeridos para esta tienda en este momento.";
        }

        StringBuilder respuesta = new StringBuilder("**Pedido urgente, de lo más urgente a lo menos urgente:**\n");
        int posicion = 1;
        for (MetricaReposicion metrica : ordenadas) {
            respuesta.append("• **").append(posicion++).append(". ")
                    .append(traducirFamiliaComercial(metrica.familia())).append("** — ")
                    .append(metrica.tiendaNombre()).append(": quedan ")
                    .append(formatearCantidad(metrica.diasHastaQuiebre())).append(" días de stock; pedir ")
                    .append(formatearCantidad(metrica.cantidadReponer())).append(" unidades.");
            if (metrica.ocultarEnOnline()) {
                respuesta.append(" Venta web pausada para reservar existencias a la tienda.");
            }
            respuesta.append('\n');
        }
        return respuesta.toString().trim();
    }

    private static String traducirFamiliaComercial(String familia) {
        return traducirFamilia(familia);
    }

    private static String traducirFamilia(String codigo) {
        if (codigo == null || codigo.isBlank()) return "Categoría sin nombre";
        return switch (normalizarFamilia(codigo)) {
            case "GROCERY I" -> "Abarrotes y Despensa";
            case "BEVERAGES" -> "Bebidas y Jugos";
            case "PRODUCE" -> "Frutas y Verduras";
            case "CLEANING" -> "Limpieza y Aseo";
            case "DAIRY" -> "Lácteos y Refrigerados";
            case "BREAD/BAKERY" -> "Panadería y Pastelería";
            case "PERSONAL CARE" -> "Cuidado Personal";
            case "POULTRY" -> "Carnes y Aves";
            case "HOME APPLIANCES" -> "Artículos del Hogar";
            case "LADIESWEAR" -> "Vestuario y Textil";
            default -> codigo.trim();
        };
    }

    private static String limpiarNombreSucursal(String nombre, int tiendaId) {
        return switch (tiendaId) {
            case 1 -> "Sucursal 1 - Formato Grande";
            case 2 -> "Sucursal 2 - Formato Mediano";
            case 3 -> "Sucursal 3 - Formato Cercanía";
            default -> {
                if (nombre == null || nombre.isBlank()) yield "Sucursal " + tiendaId;
                String limpio = nombre.replaceAll("(?i)\\s*\\((?:Quito|Guayaquil|Cuenca)\\)\\s*", " ")
                        .replaceAll("(?i)\\b(?:Quito|Guayaquil|Cuenca)\\b", " ")
                        .replaceAll("\\s+", " ").trim();
                yield limpio.isEmpty() ? "Sucursal " + tiendaId : limpio;
            }
        };
    }

    private static Integer parsearFiltroTiendaInteligencia(String valor) {
        if (valor == null || valor.isBlank() || "todas".equalsIgnoreCase(valor.trim())) return null;
        return validarTiendaId(Integer.parseInt(valor));
    }

    private static int parsearTiendaSeleccionadaInteligencia(String valor) {
        if (valor == null || valor.isBlank() || "todas".equalsIgnoreCase(valor.trim())) return 1;
        return validarTiendaId(Integer.parseInt(valor));
    }

    private static int validarTiendaId(int tiendaId) {
        if (tiendaId < 1) throw new NumberFormatException("tiendaId debe ser positivo");
        return tiendaId;
    }

    private static String traducirAccionReposicion(String accion) {
        if (accion == null || accion.isBlank()) return "";
        String normalizada = accion.toLowerCase(Locale.ROOT);
        if (normalizada.contains("bajo rop") || normalizada.contains("emitir orden de compra hoy")) {
            return "Pedir hoy antes de quedarte sin stock";
        }
        if (normalizada.contains("riesgo de quiebre") || normalizada.contains("reponer urgente")) {
            return "Stock crítico: se agota en menos de 2 días";
        }
        if (normalizada.contains("liquida sobrestock")
                || normalizada.contains("tendencia a la baja sin respuesta a promo")) {
            return "Mercadería lenta: conviene lanzar oferta para recuperar caja";
        }
        return accion;
    }

    private static String formatearCantidad(java.math.BigDecimal cantidad) {
        return cantidad == null ? "sin dato" : cantidad.stripTrailingZeros().toPlainString();
    }

    public static class AsistenteRequest {
        public String pregunta;
        public Integer tiendaId;
        public String familia;
    }
    public static class CopilotoRequest {
        public String pregunta;
        public Integer tiendaId;
        public String familia;
        public String modoEnfoque;
        public String fechaCorte;
    }
    public static class WhatsAppReporteRequest {
        public String telefono;
        public Integer tiendaId;
        public String familia;
        public String fechaCorte;
        public String mensajePersonalizado;
    }
    public static class WhatsAppEnviarRequest {
        public String mensaje;
        public String telefono;
    }
}