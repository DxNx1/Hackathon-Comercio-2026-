package dao;

import conexion.ConexionBD;
import modelo.Categoria;
import modelo.Producto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;

public class ProductoDAO {

    public boolean insertar(Producto producto) {
        String sql = "INSERT INTO producto (codigo, nombre, descripcion, precio_compra, precio_venta, stock, stock_minimo, activo, id_categoria) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        return ejecutarActualizacionTransaccional(sql, sentencia -> {
            sentencia.setString(1, producto.getCodigo());
            sentencia.setString(2, producto.getNombre());
            sentencia.setString(3, producto.getDescripcion());
            sentencia.setDouble(4, producto.getPrecioCompra());
            sentencia.setDouble(5, producto.getPrecioVenta());
            sentencia.setInt(6, producto.getStock());
            sentencia.setInt(7, producto.getStockMinimo());
            sentencia.setBoolean(8, true);
            sentencia.setInt(9, producto.getCategoria().getIdCategoria());
        }, "Error al insertar producto");
    }

    public ArrayList<Producto> listar() {
        return listar(false);
    }

    public ArrayList<Producto> listar(boolean incluirInactivos) {
        ArrayList<Producto> lista = new ArrayList<>();
        String sql = "SELECT p.*, c.nombre AS nombre_categoria FROM producto p "
                + "LEFT JOIN categoria c ON p.id_categoria = c.id_categoria "
                + (incluirInactivos ? "" : "WHERE p.activo = true ")
                + "ORDER BY p.id_producto";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                lista.add(convertirProducto(resultado));
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar productos: " + e.getMessage(), e);
        }
    }

    public ArrayList<Producto> listarMasVendidos() {
        ArrayList<Producto> lista = new ArrayList<>();
        String sql = "SELECT p.*, c.nombre AS nombre_categoria "
                + "FROM producto p LEFT JOIN categoria c ON p.id_categoria = c.id_categoria "
                + "LEFT JOIN (SELECT id_producto, SUM(cantidad) AS unidades_vendidas "
                + "FROM detalle_venta GROUP BY id_producto) v ON v.id_producto = p.id_producto "
                + "WHERE p.activo = true "
                + "ORDER BY COALESCE(v.unidades_vendidas, 0) DESC, p.stock DESC, p.nombre LIMIT 8";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                lista.add(convertirProducto(resultado));
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar productos más vendidos: " + e.getMessage(), e);
        }
    }

    public ArrayList<Producto> listarDesactivados() {
        ArrayList<Producto> lista = new ArrayList<>();
        String sql = "SELECT p.*, c.nombre AS nombre_categoria FROM producto p "
                + "LEFT JOIN categoria c ON p.id_categoria = c.id_categoria "
                + "WHERE p.activo = false ORDER BY p.nombre";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                lista.add(convertirProducto(resultado));
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al listar productos desactivados: " + e.getMessage(), e);
        }
    }

    public Producto buscarPorId(int id) {
        String sql = "SELECT p.*, c.nombre AS nombre_categoria FROM producto p "
                + "LEFT JOIN categoria c ON p.id_categoria = c.id_categoria "
                + "WHERE p.id_producto = ?";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setInt(1, id);
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() ? convertirProducto(resultado) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al buscar producto: " + e.getMessage(), e);
        }
    }

    public boolean actualizar(Producto producto) {
        String sql = "UPDATE producto SET codigo = ?, nombre = ?, descripcion = ?, precio_compra = ?, "
                + "precio_venta = ?, stock = ?, stock_minimo = ?, id_categoria = ? WHERE id_producto = ?";
        return ejecutarActualizacionTransaccional(sql, sentencia -> {
            sentencia.setString(1, producto.getCodigo());
            sentencia.setString(2, producto.getNombre());
            sentencia.setString(3, producto.getDescripcion());
            sentencia.setDouble(4, producto.getPrecioCompra());
            sentencia.setDouble(5, producto.getPrecioVenta());
            sentencia.setInt(6, producto.getStock());
            sentencia.setInt(7, producto.getStockMinimo());
            sentencia.setInt(8, producto.getCategoria().getIdCategoria());
            sentencia.setInt(9, producto.getIdProducto());
        }, "Error al actualizar producto");
    }

    public boolean actualizarFicha(Producto producto) {
        String sql = "UPDATE producto SET codigo = ?, nombre = ?, id_categoria = ?, precio_compra = ?, "
                + "precio_venta = ?, stock_minimo = ? WHERE id_producto = ?";
        return ejecutarActualizacionTransaccional(sql, sentencia -> {
            sentencia.setString(1, producto.getCodigo());
            sentencia.setString(2, producto.getNombre());
            sentencia.setInt(3, producto.getCategoria().getIdCategoria());
            sentencia.setDouble(4, producto.getPrecioCompra());
            sentencia.setDouble(5, producto.getPrecioVenta());
            sentencia.setInt(6, producto.getStockMinimo());
            sentencia.setInt(7, producto.getIdProducto());
        }, "Error al actualizar ficha de producto");
    }

    public boolean cambiarEstado(int id, boolean activo) {
        String sql = "UPDATE producto SET activo = ? WHERE id_producto = ?";
        return ejecutarActualizacionTransaccional(sql, sentencia -> {
            sentencia.setBoolean(1, activo);
            sentencia.setInt(2, id);
        }, "Error al cambiar estado del producto");
    }

    public boolean desactivar(int id) {
        return cambiarEstado(id, false);
    }

    public boolean reactivar(int id) {
        return cambiarEstado(id, true);
    }

    private boolean ejecutarActualizacionTransaccional(String sql, ConfiguradorSentencia configurador,
                                                       String mensajeError) {
        try (Connection conexion = ConexionBD.conectar()) {
            boolean transaccionIniciada = false;
            boolean resultado = false;
            RuntimeException fallo = null;
            try {
                conexion.setAutoCommit(false);
                transaccionIniciada = true;
                try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                    configurador.configurar(sentencia);
                    if (sentencia.executeUpdate() > 0) {
                        conexion.commit();
                        resultado = true;
                    } else {
                        conexion.rollback();
                    }
                }
            } catch (SQLException e) {
                if (transaccionIniciada) {
                    try {
                        conexion.rollback();
                    } catch (SQLException errorRollback) {
                        e.addSuppressed(errorRollback);
                    }
                }
                fallo = new RuntimeException(mensajeError + ": " + e.getMessage(), e);
            } finally {
                if (transaccionIniciada) {
                    try {
                        conexion.setAutoCommit(true);
                    } catch (SQLException errorRestauracion) {
                        if (fallo == null) {
                            fallo = new RuntimeException("Error al restaurar autoCommit: "
                                    + errorRestauracion.getMessage(), errorRestauracion);
                        } else {
                            fallo.addSuppressed(errorRestauracion);
                        }
                    }
                }
            }
            if (fallo != null) {
                throw fallo;
            }
            return resultado;
        } catch (SQLException e) {
            throw new RuntimeException(mensajeError + ": " + e.getMessage(), e);
        }
    }

    @FunctionalInterface
    private interface ConfiguradorSentencia {
        void configurar(PreparedStatement sentencia) throws SQLException;
    }

    private Producto convertirProducto(ResultSet resultado) throws SQLException {
        Producto producto = new Producto();
        producto.setIdProducto(resultado.getInt("id_producto"));
        producto.setCodigo(resultado.getString("codigo"));
        producto.setNombre(resultado.getString("nombre"));
        producto.setDescripcion(resultado.getString("descripcion"));
        producto.setPrecioCompra(resultado.getDouble("precio_compra"));
        producto.setPrecioVenta(resultado.getDouble("precio_venta"));
        producto.setStock(resultado.getInt("stock"));
        producto.setStockMinimo(resultado.getInt("stock_minimo"));
        producto.setActivo(resultado.getBoolean("activo"));
        int idCategoria = resultado.getInt("id_categoria");

        if (!resultado.wasNull()) {
            Categoria categoria = new Categoria();
            categoria.setIdCategoria(idCategoria);
            categoria.setNombre(resultado.getString("nombre_categoria"));
            producto.setCategoria(categoria);
        }
        return producto;
    }

    public ArrayList<Producto> productosStockBajo() {
        ArrayList<Producto> lista = new ArrayList<>();
        String sql = "SELECT p.*, c.nombre AS nombre_categoria FROM producto p "
                + "LEFT JOIN categoria c ON p.id_categoria = c.id_categoria "
                + "WHERE p.activo = true AND p.stock <= p.stock_minimo ORDER BY p.stock ASC";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            while (resultado.next()) {
                lista.add(convertirProducto(resultado));
            }
            return lista;
        } catch (SQLException e) {
            throw new RuntimeException("Error al buscar productos con stock bajo: " + e.getMessage(), e);
        }
    }

    public int contarProductos() {
        String sql = "SELECT COUNT(*) AS cantidad FROM producto WHERE activo = true";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql);
             ResultSet resultado = sentencia.executeQuery()) {
            return resultado.next() ? resultado.getInt("cantidad") : 0;
        } catch (SQLException e) {
            throw new RuntimeException("Error al contar productos: " + e.getMessage(), e);
        }
    }

    public boolean registrarSalidaInventario(int idProducto, int cantidad, String tipo, String referencia) {
        String sqlStock = "UPDATE producto SET stock = stock - ? WHERE id_producto = ? AND stock >= ?";
        String sqlMovimiento = "INSERT INTO movimiento_inventario (id_producto, tipo, cantidad, referencia) "
                + "VALUES (?, ?, ?, ?)";
        String mensajeError = "Error al registrar salida de inventario";

        try (Connection conexion = ConexionBD.conectar()) {
            boolean resultado = false;
            RuntimeException fallo = null;
            try {
                conexion.setAutoCommit(false);
                try (PreparedStatement sentenciaStock = conexion.prepareStatement(sqlStock);
                     PreparedStatement sentenciaMovimiento = conexion.prepareStatement(sqlMovimiento)) {
                    sentenciaStock.setInt(1, cantidad);
                    sentenciaStock.setInt(2, idProducto);
                    sentenciaStock.setInt(3, cantidad);

                    if (sentenciaStock.executeUpdate() == 0) {
                        conexion.rollback();
                    } else {
                        sentenciaMovimiento.setInt(1, idProducto);
                        sentenciaMovimiento.setString(2, tipo);
                        sentenciaMovimiento.setInt(3, cantidad);
                        sentenciaMovimiento.setString(4, referencia);
                        sentenciaMovimiento.executeUpdate();
                        conexion.commit();
                        resultado = true;
                    }
                }
            } catch (SQLException e) {
                try {
                    conexion.rollback();
                } catch (SQLException errorRollback) {
                    e.addSuppressed(errorRollback);
                }
                fallo = new RuntimeException(mensajeError + ": " + e.getMessage(), e);
            }

            try {
                conexion.setAutoCommit(true);
            } catch (SQLException errorRestauracion) {
                if (fallo == null) {
                    fallo = new RuntimeException("Error al restaurar autoCommit tras la salida de inventario: "
                            + errorRestauracion.getMessage(), errorRestauracion);
                } else {
                    fallo.addSuppressed(errorRestauracion);
                }
            }

            if (fallo != null) {
                throw fallo;
            }
            return resultado;
        } catch (SQLException e) {
            throw new RuntimeException(mensajeError + ": " + e.getMessage(), e);
        }
    }

    public boolean ajustarInventario(int idProducto, int diferencia, String referencia) {
        String sqlStock = "UPDATE producto SET stock = stock + ? WHERE id_producto = ? AND stock + ? >= 0";
        String sqlMovimiento = "INSERT INTO movimiento_inventario (id_producto, tipo, cantidad, referencia) "
                + "VALUES (?, 'AJUSTE', ?, ?)";
        String mensajeError = "Error al ajustar inventario";

        try (Connection conexion = ConexionBD.conectar()) {
            boolean resultado = false;
            RuntimeException fallo = null;
            try {
                conexion.setAutoCommit(false);
                try (PreparedStatement sentenciaStock = conexion.prepareStatement(sqlStock);
                     PreparedStatement sentenciaMovimiento = conexion.prepareStatement(sqlMovimiento)) {
                    sentenciaStock.setInt(1, diferencia);
                    sentenciaStock.setInt(2, idProducto);
                    sentenciaStock.setInt(3, diferencia);

                    if (sentenciaStock.executeUpdate() == 0) {
                        conexion.rollback();
                    } else {
                        sentenciaMovimiento.setInt(1, idProducto);
                        sentenciaMovimiento.setInt(2, diferencia);
                        sentenciaMovimiento.setString(3, referencia);
                        sentenciaMovimiento.executeUpdate();
                        conexion.commit();
                        resultado = true;
                    }
                }
            } catch (SQLException e) {
                try {
                    conexion.rollback();
                } catch (SQLException errorRollback) {
                    e.addSuppressed(errorRollback);
                }
                fallo = new RuntimeException(mensajeError + ": " + e.getMessage(), e);
            }

            try {
                conexion.setAutoCommit(true);
            } catch (SQLException errorRestauracion) {
                if (fallo == null) {
                    fallo = new RuntimeException("Error al restaurar autoCommit tras el ajuste de inventario: "
                            + errorRestauracion.getMessage(), errorRestauracion);
                } else {
                    fallo.addSuppressed(errorRestauracion);
                }
            }

            if (fallo != null) {
                throw fallo;
            }
            return resultado;
        } catch (SQLException e) {
            throw new RuntimeException(mensajeError + ": " + e.getMessage(), e);
        }
    }

    public boolean existeCodigo(String codigo, int idProducto) {
        String sql = "SELECT COUNT(*) FROM producto WHERE codigo = ? AND id_producto <> ?";
        try (Connection conexion = ConexionBD.conectar();
             PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            sentencia.setString(1, codigo);
            sentencia.setInt(2, idProducto);
            try (ResultSet resultado = sentencia.executeQuery()) {
                return resultado.next() && resultado.getInt(1) > 0;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al comprobar código de producto: " + e.getMessage(), e);
        }
    }
}
