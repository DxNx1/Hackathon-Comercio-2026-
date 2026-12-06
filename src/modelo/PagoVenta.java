package modelo;

public class PagoVenta {
    private String metodoPago;
    private double monto;
    private double vuelto;

    public PagoVenta() {
    }

    public PagoVenta(String metodoPago, double monto, double vuelto) {
        this.metodoPago = metodoPago;
        this.monto = monto;
        this.vuelto = vuelto;
    }

    public String getMetodoPago() {
        return metodoPago;
    }

    public void setMetodoPago(String metodoPago) {
        this.metodoPago = metodoPago;
    }

    public double getMonto() {
        return monto;
    }

    public void setMonto(double monto) {
        this.monto = monto;
    }

    public double getVuelto() {
        return vuelto;
    }

    public void setVuelto(double vuelto) {
        this.vuelto = vuelto;
    }
}
