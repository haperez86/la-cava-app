package co.lacava.gestion.inventory.application;

/** Conteos del historial de movimientos filtrado: entradas, salidas y ajustes, y el total. */
public record MovementSummary(long entries, long exits, long adjustments, long total) {
}
