export const DATE_RANGE_INCOMPLETE = 'Indica la fecha inicial y la final.';
export const DATE_RANGE_ORDER = 'La fecha inicial no puede ser posterior a la final.';

/**
 * Valida un rango 'AAAA-MM-DD' de `<input type="date">`; '' si es válido. Con `requireBoth` exige ambas fechas
 * (el campo vacío del input date es ''); sin él, cada extremo puede quedar abierto.
 */
export function dateRangeError(from: string, to: string, requireBoth = false): string {
  if (requireBoth && (!from || !to)) {
    return DATE_RANGE_INCOMPLETE;
  }
  return from && to && from > to ? DATE_RANGE_ORDER : '';
}
