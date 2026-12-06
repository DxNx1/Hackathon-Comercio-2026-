package servicio;

import conexion.ConexionBD;
import dao.VentaDAO;
import modelo.DetalleVenta;
import modelo.PagoVenta;
import modelo.Venta;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class VentaService {
    private static final double TOLERANCIA_MONETARIA = 0.0001;
    private final VentaDAO ventaDAO = new VentaDAO();

    public int realizarVenta(int idUsuario, ArrayList<DetalleVenta> detalles) {
        return realizarVentaInterna(idUsuario, detalles, null);
    }

    public int realizarVenta(int idUsuario, ArrayList<DetalleVenta> detalles, ArrayList<PagoVenta> pagos) {
        return realizarVentaInterna(idUsuario, detalles, pagos);
    }

    private int realizarVentaInterna(int idUsuario, ArrayList<DetalleVenta> detalles, ArrayList<PagoVenta> pagosSolicitados) {
        if (detalles == null || detalles.isEmpty()) {
            return 0;
        }

        try (Connection conexion = ConexionBD.conectar()) {
            conexion.setAutoCommit(false);
            try {
                double total = 0;
                Map<Integer, Integer> cantidadesPorProducto = new TreeMap<>();
                for (DetalleVenta detalle : detalles) {
                    if (detalle == null) {
                        throw new IllegalArgumentException("La venta contiene un producto inválido");
                    }
                    if (detalle.getCantidad() <= 0) {
                        throw new IllegalArgumentException("La cantidad de cada producto debe ser mayor que cero");
                    }
                    cantidadesPorProducto.merge(detalle.getIdProducto(), detalle.getCantidad(), Math::addExact);
                }

                Map<Integer, Double> preciosPorProducto = new TreeMap<>();
                String sqlStock = "SELECT stock, precio_venta FROM producto "
                        + "WHERE id_producto = ? AND activo = true FOR UPDATE";
                try (PreparedStatement sentenciaStock = conexion.prepareStatement(sqlStock)) {
                    for (Map.Entry<Integer, Integer> entrada : cantidadesPorProducto.entrySet()) {
                        sentenciaStock.setInt(1, entrada.getKey());
                        try (ResultSet resultado = sentenciaStock.executeQuery()) {
                            if (!resultado.next() || resultado.getInt("stock") < entrada.getValue()) {
                                conexion.rollback();
                                return 0;
                            }
                            preciosPorProducto.put(entrada.getKey(), resultado.getDouble("precio_venta"));
                        }
                    }
                }

                for (DetalleVenta detalle : detalles) {
                    Double precio = preciosPorProducto.get(detalle.getIdProducto());
                    if (precio == null) {
                        throw new IllegalArgumentException("Producto no disponible: " + detalle.getIdProducto());
                    }
                    detalle.setPrecioUnitario(precio);
                    detalle.setSubtotal(detalle.getPrecioUnitario() * detalle.getCantidad());
                    total += detalle.getSubtotal();
                }

                ArrayList<PagoVenta> pagos = normalizarPagos(pagosSolicitados, total);
                Venta venta = new Venta();
                venta.setIdUsuario(idUsuario);
                venta.setTotal(total);
                venta.setMetodoPago(pagos.size() == 1 ? pagos.get(0).getMetodoPago() : "Mixto");
                int idVenta = ventaDAO.crearVenta(conexion, venta, detalles, pagos);

                String vendedor = obtenerNombreVendedor(conexion, idUsuario);
                String referencia = crearReferencia(idVenta, pagos, detalles, vendedor);
                String sqlActualizarStock = "UPDATE producto SET stock = stock - ? WHERE id_producto = ?";
                String sqlMovimiento = "INSERT INTO movimiento_inventario "
                        + "(id_producto, tipo, cantidad, referencia) VALUES (?, 'SALIDA', ?, ?)";
                try (PreparedStatement sentenciaStock = conexion.prepareStatement(sqlActualizarStock);
                     PreparedStatement sentenciaMovimiento = conexion.prepareStatement(sqlMovimiento)) {
                    for (DetalleVenta detalle : detalles) {
                        sentenciaStock.setInt(1, detalle.getCantidad());
                        sentenciaStock.setInt(2, detalle.getIdProducto());
                        if (sentenciaStock.executeUpdate() != 1) {
                            throw new SQLException("No se pudo actualizar el stock del producto " + detalle.getIdProducto());
                        }

                        sentenciaMovimiento.setInt(1, detalle.getIdProducto());
                        sentenciaMovimiento.setInt(2, detalle.getCantidad());
                        sentenciaMovimiento.setString(3, referencia);
                        sentenciaMovimiento.executeUpdate();
                    }
                }

                conexion.commit();
                return idVenta;
            } catch (SQLException | RuntimeException e) {
                try {
                    conexion.rollback();
                } catch (SQLException errorRollback) {
                    e.addSuppressed(errorRollback);
                }
                if (e instanceof SQLException errorSql) {
                    throw new RuntimeException("Error al realizar la venta: " + errorSql.getMessage(), errorSql);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al realizar la venta: " + e.getMessage(), e);
        }
    }

    private ArrayList<PagoVenta> normalizarPagos(ArrayList<PagoVenta> pagosSolicitados, double total) {
        ArrayList<PagoVenta> origen = pagosSolicitados;
        if (origen == null) {
            origen = new ArrayList<>();
            origen.add(new PagoVenta("Efectivo", total, 0));
        }
        if (origen.isEmpty()) {
            throw new IllegalArgumentException("Debe registrar al menos un medio de pago");
        }

        ArrayList<PagoVenta> pagos = new ArrayList<>();
        double pendiente = total;
        for (PagoVenta solicitado : origen) {
            if (solicitado == null || solicitado.getMetodoPago() == null) {
                throw new IllegalArgumentException("Cada pago debe incluir un método y un monto");
            }
            String metodo = solicitado.getMetodoPago().trim();
            if (!Set.of("Efectivo", "Débito", "Transferencia").contains(metodo)) {
                throw new IllegalArgumentException("Método de pago no válido: " + metodo);
            }
            double monto = solicitado.getMonto();
            if (!Double.isFinite(monto) || monto <= 0) {
                throw new IllegalArgumentException("El monto de cada pago debe ser mayor que cero");
            }

            double vuelto = 0;
            if (metodo.equals("Efectivo")) {
                vuelto = Math.max(0, monto - pendiente);
                pendiente = Math.max(0, pendiente - monto);
            } else {
                if (monto - pendiente > TOLERANCIA_MONETARIA) {
                    throw new IllegalArgumentException("Débito o transferencia no puede exceder el saldo pendiente");
                }
                pendiente = Math.max(0, pendiente - monto);
            }
            pagos.add(new PagoVenta(metodo, monto, vuelto));
        }
        if (pendiente > TOLERANCIA_MONETARIA) {
            throw new IllegalArgumentException("Los pagos no cubren el total de la venta");
        }
        return pagos;
    }

    private String obtenerNombreVendedor(Connection conexion, int idUsuario) throws SQLException {
        String sql = "SELECT nombre FROM usuario WHERE id_usuario = ?";
        try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, idUsuario);
            try (ResultSet resultado = sentencia.executeQuery()) {
                if (!resultado.next()) {
                    throw new IllegalArgumentException("No se encontró el usuario que registra la venta");
                }
                String nombre = resultado.getString("nombre").trim();
                String[] partes = nombre.split("\\s+");
                if (partes.length < 2) {
                    return nombre;
                }
                return partes[0] + " " + partes[partes.length - 1].substring(0, 1).toUpperCase(Locale.ROOT) + ".";
            }
        }
    }

    private String crearReferencia(int idVenta, ArrayList<PagoVenta> pagos,
                                   ArrayList<DetalleVenta> detalles, String vendedor) {
        Set<String> resumenes = new LinkedHashSet<>();
        for (PagoVenta pago : pagos) {
            resumenes.add(simplificarMetodo(pago.getMetodoPago()));
        }
        String resumen = pagos.size() == 1
                ? pagos.get(0).getMetodoPago()
                : "Mixto (" + String.join("/", resumenes) + ")";
        int unidades = detalles.stream().mapToInt(DetalleVenta::getCantidad).sum();
        String referencia = "Venta #" + idVenta + " · " + resumen + " · " + unidades + " unid. (" + vendedor + ")";
        return referencia.length() > 90 ? referencia.substring(0, 90) : referencia;
    }

    private String simplificarMetodo(String metodo) {
        return switch (metodo) {
            case "Efectivo" -> "Efec";
            case "Débito" -> "Déb";
            case "Transferencia" -> "Transf";
            default -> metodo;
        };
    }
}
