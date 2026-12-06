package controlador;
import dao.ProductoDAO;
import modelo.DetalleVenta;
import modelo.PagoVenta;
import modelo.Producto;
import servicio.VentaService;
import java.util.ArrayList;

public class VentaController {
    private ProductoDAO productoDAO;
    private VentaService ventaService;
    public VentaController() {
        productoDAO = new ProductoDAO();
        ventaService = new VentaService();
    }
    public ArrayList<Producto> listarProductos() {
        return productoDAO.listar();
    }
    public int realizarVenta(int idUsuario, ArrayList<DetalleVenta> detalles) {
        return ventaService.realizarVenta(idUsuario, detalles);
    }
    public int realizarVenta(int idUsuario, ArrayList<DetalleVenta> detalles, ArrayList<PagoVenta> pagos) {
        return ventaService.realizarVenta(idUsuario, detalles, pagos);
    }
}