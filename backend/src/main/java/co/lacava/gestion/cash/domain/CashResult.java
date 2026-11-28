package co.lacava.gestion.cash.domain;

import java.math.BigDecimal;

/**
 * Resultado de un arqueo/cierre según la diferencia entre contado y esperado.
 * No se guarda en una columna aparte: se calcula a partir de {@code difference}.
 */
public enum CashResult {

    EXACT,
    SHORT,
    OVER;

    public static CashResult of(BigDecimal difference) {
        return switch (difference.signum()) {
            case 0 -> EXACT;
            case -1 -> SHORT;
            default -> OVER;
        };
    }
}
