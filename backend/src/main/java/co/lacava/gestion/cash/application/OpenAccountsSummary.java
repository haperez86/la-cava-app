package co.lacava.gestion.cash.application;

import java.math.BigDecimal;

/** Cuentas con pedidos abiertos aún sin cobrar: cuántas y el valor pendiente (S16). */
public record OpenAccountsSummary(int count, BigDecimal total) {

    /** Misma cantidad y mismo valor (compara el valor sin depender de la escala). */
    public boolean sameAs(OpenAccountsSummary other) {
        return other != null && count == other.count && total.compareTo(other.total) == 0;
    }
}
