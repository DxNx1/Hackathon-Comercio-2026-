package controlador;
import dao.ProductoDAO;
import modelo.Producto;
import java.util.ArrayList;

public class ProductoController {
    private ProductoDAO dao;
    public ProductoController() {
        dao = new ProductoDAO();
    }
    public boolean insertarProducto(Producto producto) {
        return dao.insertar(producto);
    }
    public ArrayList<Producto> listarProductos() {
        return dao.listar();
    }
    public ArrayList<Producto> listarProductos(boolean incluirInactivos) {
        return dao.listar(incluirInactivos);
    }
    public ArrayList<Producto> listarMasVendidos() {
        return dao.listarMasVendidos();
    }
    public ArrayList<Producto> listarProductosDesactivados() {
        return dao.listarDesactivados();
    }
    public Producto buscarPorId(int id) {
        return dao.buscarPorId(id);
    }
    public boolean actualizarProducto(Producto producto) {
        return dao.actualizar(producto);
    }
    public boolean actualizarFichaProducto(Producto producto) {
        return dao.actualizarFicha(producto);
    }
    public boolean cambiarEstadoProducto(int id, boolean activo) {
        return dao.cambiarEstado(id, activo);
    }
    public boolean desactivarProducto(int id) {
        return dao.desactivar(id);
    }
    public boolean reactivarProducto(int id) {
        return dao.reactivar(id);
    }
    public boolean registrarSalidaInventario(int idProducto, int cantidad, String tipo, String referencia) {
        return dao.registrarSalidaInventario(idProducto, cantidad, tipo, referencia);
    }
    public boolean ajustarInventario(int idProducto, int diferencia, String referencia) {
        return dao.ajustarInventario(idProducto, diferencia, referencia);
    }
    public boolean existeCodigo(String codigo, int idProducto) {
        return dao.existeCodigo(codigo, idProducto);
    }
    public ArrayList<Producto> productosStockBajo() {
        return dao.productosStockBajo();
    }
}