package controlador;
import dao.DetalleCompraDAO;
import modelo.DetalleCompra;

import java.util.ArrayList;

public class DetalleCompraController {

    private DetalleCompraDAO dao;

    public DetalleCompraController() {
        dao = new DetalleCompraDAO();
    }
    public ArrayList<DetalleCompra> listarPorCompra(int idCompra) {
        return dao.listarPorCompra(idCompra);
    }
}