package controlador;
import dao.MovimientoInventarioDAO;
import modelo.MovimientoInventario;
import java.util.ArrayList;
import java.time.LocalDateTime;

public class MovimientoInventarioController {

    private MovimientoInventarioDAO dao;
    public MovimientoInventarioController() {
        dao = new MovimientoInventarioDAO();
    }
    public ArrayList<MovimientoInventario> listarMovimientosPorFecha(LocalDateTime fechaInicio, LocalDateTime fechaFin) {
        return dao.listarPorFecha(fechaInicio, fechaFin);
    }
    public ArrayList<MovimientoInventario> listarMovimientos() {
        return dao.listar();
    }
}