export const CONTROL_UNITS = ['Unidad', 'Paquete', 'Gramo', 'Kilogramo', 'Mililitro', 'Litro', 'Botella'] as const;
export const DEFAULT_CONTROL_UNIT = 'Unidad';

/** P8: unidad de control que fija el backend según el tipo de porción. */
export const PORTION_UNIT_LABELS = { PORTION: 'Porción', SHOT: 'Shot' } as const;
/** Etiquetas en plural para columnas y vistas previas. */
export const PORTION_PLURAL_LABELS = { PORTION: 'Porciones', SHOT: 'Shots' } as const;

/**
 * Lleva el valor guardado (p. ej. `UNIDAD`, `botella`) a la opción canónica del selector, sin distinguir
 * mayúsculas ni espacios. Un valor desconocido existente (p. ej. «Copa») se conserva tal cual; vacío → «Unidad».
 * No modifica datos guardados: solo normaliza lo que se muestra y lo que se envía al guardar.
 */
export function normalizeControlUnit(value: string | null | undefined): string {
  const trimmed = (value ?? '').trim();
  if (!trimmed) return DEFAULT_CONTROL_UNIT;
  const lower = trimmed.toLowerCase();
  return CONTROL_UNITS.find((unit) => unit.toLowerCase() === lower) ?? trimmed;
}
