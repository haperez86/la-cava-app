package co.lacava.gestion.cash.domain;

import java.math.BigDecimal;

/**
 * Resultado de un arqueo/cierre según la diferencia entre contado y esperado.
 * No se guarda en una columna aparte: se calcula a partir de {@code difference}.
 */
public enum CashResult {

    EXACT,
    SHORT,
    OVER,
    /** Conciliación sin total reportado: no se calcula diferencia (LCV-HU-32, D55). */
    PENDING;

    public static CashResult of(BigDecimal difference) {
        return switch (difference.signum()) {
            case 0 -> EXACT;
            case -1 -> SHORT;
            default -> OVER;
        };
    }

    /**
     * Resultado de una conciliación de datáfono o transferencias: sin total reportado es {@link #PENDING}; si no, el
     * de {@code reportado - esperado}. El frontend aplica la misma regla.
     */
    public static CashResult ofReconciliation(BigDecimal reported, BigDecimal expected) {
        return reported == null ? PENDING : of(reported.subtract(expected));
    }
}
