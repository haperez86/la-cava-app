import { normalizeControlUnit } from './control-unit';

describe('normalizeControlUnit', () => {
  it('S17 maps stored values to the canonical option ignoring case and spaces', () => {
    expect(normalizeControlUnit('UNIDAD')).toBe('Unidad');
    expect(normalizeControlUnit('BOTELLA')).toBe('Botella');
    expect(normalizeControlUnit('botella')).toBe('Botella');
    expect(normalizeControlUnit('  Litro ')).toBe('Litro');
  });

  it('S17 keeps an unknown existing value untouched (trimmed)', () => {
    expect(normalizeControlUnit('Copa')).toBe('Copa');
    expect(normalizeControlUnit(' Tabla ')).toBe('Tabla');
  });

  it('S17 defaults an empty value to Unidad', () => {
    expect(normalizeControlUnit('')).toBe('Unidad');
    expect(normalizeControlUnit('   ')).toBe('Unidad');
    expect(normalizeControlUnit(null)).toBe('Unidad');
    expect(normalizeControlUnit(undefined)).toBe('Unidad');
  });
});
