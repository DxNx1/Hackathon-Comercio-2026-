package controlador;
import dao.ProductoDAO;
import modelo.DetalleCompra;
import modelo.Producto;
import servicio.CompraService;
import java.util.ArrayList;

public class CompraController {
    private ProductoDAO productoDAO;
    private CompraService compraService;
    public CompraController() {
        productoDAO = new ProductoDAO();
        compraService = new CompraService();
    }
    public ArrayList<Producto> listarProductos() {
        return productoDAO.listar();
    }
    public int realizarCompra(int idUsuario, ArrayList<DetalleCompra> detalles, String proveedorFactura) {
        return compraService.realizarCompra(idUsuario, detalles, proveedorFactura);
    }
    public int realizarCompra(int idUsuario, ArrayList<DetalleCompra> detalles) {
        return realizarCompra(idUsuario, detalles, "");
    }
}