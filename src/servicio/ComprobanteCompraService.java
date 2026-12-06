package servicio;

import conexion.ConexionBD;
import modelo.DetalleCompra;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;

public class ComprobanteCompraService {

    public boolean generarComprobante(int idCompra, ArrayList<DetalleCompra> detalles, double total, String nombreUsuario) {
        LocalDateTime ahora = LocalDateTime.now();
        DateTimeFormatter formatoFecha = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
        DateTimeFormatter formatoCarpeta = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        DateTimeFormatter formatoArchivo = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
        String fecha = ahora.format(formatoFecha);
        String nombreCarpeta = ahora.format(formatoCarpeta);
        String nombreArchivo = "compra_" + String.format("%04d", idCompra) + "_" + ahora.format(formatoArchivo) + ".txt";
        File carpeta = new File("comprobantes" + File.separator + "compras" + File.separator + nombreCarpeta);

        if (!carpeta.exists()) {
            if (!carpeta.mkdirs()) {
                System.out.println("No se pudo crear la carpeta de " + "comprobantes de compra.");
                return false;
            }
        }

        File archivoComprobante = new File(carpeta, nombreArchivo);

        try {
            FileWriter archivo = new FileWriter(archivoComprobante);
            archivo.write("========================================\n");
            archivo.write("              STOCKPYME\n");
            archivo.write("          COMPROBANTE DE COMPRA\n");
            archivo.write("========================================\n\n");
            archivo.write("Numero de compra: " + idCompra + "\n");
            archivo.write("Fecha: " + fecha + "\n\n");
            archivo.write("Usuario: " + nombreUsuario + "\n\n");
            archivo.write("----------------------------------------\n");
            archivo.write("PRODUCTOS\n");
            archivo.write("----------------------------------------\n");
            for (DetalleCompra detalle : detalles) {
                String nombreProducto = obtenerNombreProducto(detalle.getIdProducto());
                archivo.write("Producto: " + nombreProducto + "\n");
                archivo.write("Cantidad: " + detalle.getCantidad() + "\n");
                archivo.write("Precio compra: $" + detalle.getPrecioCompra() + "\n");
                archivo.write("Subtotal: $" + detalle.getSubtotal() + "\n");
                archivo.write("----------------------------------------\n");
            }
            archivo.write("\nTOTAL: $" + total + "\n");
            archivo.write("========================================\n");

            archivo.close();
            System.out.println("Comprobante de compra generado en: " + archivoComprobante.getAbsolutePath());
            return true;

        } catch (IOException e) {
            System.out.println("Error al generar comprobante de compra: " + e.getMessage());
            return false;
        }
    }

    private String obtenerNombreProducto(int idProducto) {

        String nombre = "Producto no encontrado";

        String sql = "SELECT nombre " + "FROM producto " + "WHERE id_producto = ?";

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