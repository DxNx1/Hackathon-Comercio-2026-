package modelo;

import java.math.BigDecimal;

public record MetricaReposicion(
        int id,
        int tiendaId,
        String tiendaNombre,
        String familia,
        String clasificacionAbc,
        BigDecimal stockActualEstimado,
        BigDecimal stockMinimoDinamico,
        BigDecimal puntoReorden,
        BigDecimal cantidadReponer,
        BigDecimal diasHastaQuiebre,
        BigDecimal ventaPerdidaTotal,
        String diagnosticoRotacion,
        String accionSugerida,
        boolean ocultarEnOnline
) {}