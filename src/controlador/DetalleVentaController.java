package controlador;
import dao.DetalleVentaDAO;
import modelo.DetalleVenta;
import java.util.ArrayList;

public class DetalleVentaController {

    private DetalleVentaDAO dao;

    public DetalleVentaController() {
        dao = new DetalleVentaDAO();
    }
    public ArrayList<DetalleVenta> listarPorVenta(
            int idVenta) {
        return dao.listarPorVenta(idVenta);
    }
}