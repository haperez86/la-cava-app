package co.lacava.gestion.cash.application;

import java.util.List;

/** Detalle de un turno del historial: el turno completo (movimientos, conteo, conciliación) y lo facturado por medio. */
public record CashSessionDetail(CashSessionView session, List<CashSessionSummary.MethodTotal> totalsByMethod) {
}
