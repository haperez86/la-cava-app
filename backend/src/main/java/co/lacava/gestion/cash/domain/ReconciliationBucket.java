package co.lacava.gestion.cash.domain;

import java.util.List;

/**
 * Balde de conciliación de un turno (S14): medio + marca de transferencia histórica. Un turno abierto durante la
 * migración V15 puede tener facturas {@code TRANSFER} históricas y nuevas, que se concilian por separado.
 */
public record ReconciliationBucket(ReconciledMethod method, boolean legacy) {

    public static final String LEGACY_TRANSFER_LABEL = "Transferencia sin especificar";

    /** Baldes que siempre se muestran, en orden; el histórico solo aparece si tiene facturas o un reportado guardado. */
    public static final List<ReconciliationBucket> ALWAYS = List.of(
            new ReconciliationBucket(ReconciledMethod.TRANSFER, false),
            new ReconciliationBucket(ReconciledMethod.CARD, false),
            new ReconciliationBucket(ReconciledMethod.NEQUI, false),
            new ReconciliationBucket(ReconciledMethod.DAVIPLATA, false));

    public static final ReconciliationBucket LEGACY_TRANSFER = new ReconciliationBucket(ReconciledMethod.TRANSFER,
            true);

    public ReconciliationBucket {
        if (legacy && method != ReconciledMethod.TRANSFER) {
            throw new IllegalArgumentException("Solo TRANSFER admite la marca histórica.");
        }
    }

    public String label() {
        return legacy ? LEGACY_TRANSFER_LABEL : method.getLabel();
    }
}
