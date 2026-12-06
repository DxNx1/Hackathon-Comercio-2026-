package controlador;
import dao.DashboardDAO;
import dao.ProductoDAO;
import java.time.LocalDate;

public class DashboardController {
    private DashboardDAO dashboardDAO;
    private ProductoDAO productoDAO;
    public DashboardController() {
        dashboardDAO = new DashboardDAO();
        productoDAO = new ProductoDAO();
    }
    public int contarProductos() {
        return productoDAO.contarProductos();
    }
    public int contarStockBajo() {
        return productoDAO.productosStockBajo().size();
    }
    public double ventasHoy() {
        return dashboardDAO.ventasHoy();
    }
    public double comprasHoy() {
        return dashboardDAO.comprasHoy();
    }
    public double ventasPorFecha(LocalDate fecha) {
        return dashboardDAO.ventasPorFecha(fecha);
    }
    public double comprasPorFecha(LocalDate fecha) {
        return dashboardDAO.comprasPorFecha(fecha);
    }
    public int contarVentasPorFecha(LocalDate fecha) {
        return dashboardDAO.contarVentasPorFecha(fecha);
    }
}