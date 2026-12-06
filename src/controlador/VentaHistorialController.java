package controlador;
import dao.VentaHistorialDAO;
import modelo.PagoVenta;
import modelo.Venta;
import java.time.LocalDate;
import java.util.ArrayList;

public class VentaHistorialController {

    private VentaHistorialDAO dao;

    public VentaHistorialController() {
        dao = new VentaHistorialDAO();
    }

    public ArrayList<Venta> listarVentasPorFecha(LocalDate fecha) {
        return dao.listarPorFecha(fecha);
    }

    public ArrayList<Venta> listarVentasPorFechaYUsuario(LocalDate fecha, int idUsuario) {
        return dao.listarPorFechaYUsuario(fecha, idUsuario);
    }

    public boolean perteneceAUsuario(int idVenta, int idUsuario) {
        return dao.perteneceAUsuario(idVenta, idUsuario);
    }

    public ArrayList<PagoVenta> listarPagosPorVenta(int idVenta) {
        return dao.listarPagosPorVenta(idVenta);
    }
}