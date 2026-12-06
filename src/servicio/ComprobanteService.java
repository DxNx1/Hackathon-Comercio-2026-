package servicio;

import conexion.ConexionBD;
import modelo.DetalleVenta;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;

public class ComprobanteService {

    public boolean generarComprobante(int idVenta, ArrayList<DetalleVenta> detalles, double total, String nombreUsuario) {
        LocalDateTime ahora = LocalDateTime.now();
        DateTimeFormatter formatoFecha = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
        DateTimeFormatter formatoCarpeta = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        DateTimeFormatter formatoArchivo = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
        String fecha = ahora.format(formatoFecha);
        String nombreCarpeta = ahora.format(formatoCarpeta);
        String nombreArchivo = "venta_" + String.format("%04d", idVenta) + "_" + ahora.format(formatoArchivo) + ".txt";

        File carpeta = new File("comprobantes" + File.separator + "ventas" + File.separator + nombreCarpeta);

        if (!carpeta.exists()) {
            if (!carpeta.mkdirs()) {
                System.out.println("No se pudo crear la carpeta de comprobantes.");
                return false;
            }
        }

        File archivoComprobante = new File(carpeta, nombreArchivo);

        try {
            FileWriter archivo = new FileWriter(archivoComprobante);
            archivo.write("========================================\n");
            archivo.write("              STOCKPYME\n");
            archivo.write("          COMPROBANTE DE VENTA\n");
            archivo.write("========================================\n\n");
            archivo.write("Numero de venta: " + idVenta + "\n");
            archivo.write("Fecha: " + fecha + "\n\n");
            archivo.write("Vendedor: " + nombreUsuario + "\n\n");
            archivo.write("----------------------------------------\n");
            archivo.write("PRODUCTOS\n");
            archivo.write("----------------------------------------\n");

            for (DetalleVenta detalle : detalles) {
                String nombreProducto = obtenerNombreProducto(detalle.getIdProducto());

                archivo.write("Producto: " + nombreProducto + "\n");
                archivo.write("Cantidad: " + detalle.getCantidad() + "\n");
                archivo.write("Precio unitario: $" + detalle.getPrecioUnitario() + "\n");
                archivo.write("Subtotal: $" + detalle.getSubtotal() + "\n");
                archivo.write("----------------------------------------\n");
            }
            archivo.write("\nTOTAL: $" + total + "\n");
            archivo.write("========================================\n\n");
            archivo.write("       Gracias por su compra\n");
            archivo.write("            STOCKPYME\n");
            archivo.write("========================================\n");

            archivo.close();

            System.out.println("Comprobante generado en: " + archivoComprobante.getAbsolutePath());
            return true;

        } catch (IOException e) {
            System.out.println("Error al generar comprobante: " + e.getMessage());
            return false;
        }
    }

    private String obtenerNombreProducto(int idProducto) {
        String nombre = "Producto no encontrado";
        String sql = "SELECT nombre FROM producto " + "WHERE id_producto = ?";

        try {
            Connection conexion = ConexionBD.conectar();
            PreparedStatement sentencia = conexion.prepareStatement(sql);
            sentencia.setInt(1, idProducto);
            ResultSet resultado = sentencia.executeQuery();
            if (resultado.next()) {
                nombre = resultado.getString("nombre");
            }
            resultado.close();
            sentencia.close();
            conexion.close();

        } catch (Exception e) {
            System.out.println("Error al obtener producto: " + e.getMessage()
            );
        }
        return nombre;
    }
}