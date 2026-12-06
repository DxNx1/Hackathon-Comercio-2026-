package controlador;
import dao.CompraHistorialDAO;
import modelo.Compra;
import java.time.LocalDate;
import java.util.ArrayList;

public class CompraHistorialController {

    private CompraHistorialDAO dao;

    public CompraHistorialController() {
        dao = new CompraHistorialDAO();
    }
    public ArrayList<Compra> listarComprasPorFecha(LocalDate fecha) {
        return dao.listarComprasPorFecha(fecha);
    }
}