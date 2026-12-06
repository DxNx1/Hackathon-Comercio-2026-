package modelo;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PuntoPrediccion(
        LocalDate fecha,
        String tipoDato,
        BigDecimal ventaReal,
        BigDecimal prediccionProphet,
        BigDecimal limiteInferior,
        BigDecimal limiteSuperior,
        BigDecimal prediccionBaseline,
        BigDecimal mapeProphet,
        BigDecimal mapeBaseline
) {}