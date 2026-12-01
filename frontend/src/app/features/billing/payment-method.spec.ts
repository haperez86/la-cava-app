import { PaymentMethod } from './billing.model';
import {
  CHARGE_METHODS,
  LEGACY_TRANSFER_LABEL,
  paymentMethodLabel,
  requiresReference,
} from './payment-method';

describe('paymentMethodLabel (S1, S14)', () => {
  it('S1 each method has its own label: Efectivo, Nequi, Daviplata, Transferencia and Datáfono', () => {
    const expected: [PaymentMethod, string][] = [
      ['CASH', 'Efectivo'],
      ['NEQUI', 'Nequi'],
      ['DAVIPLATA', 'Daviplata'],
      ['TRANSFER', 'Transferencia'],
      ['CARD', 'Datáfono'],
    ];
    for (const [method, label] of expected) {
      expect(paymentMethodLabel(method)).toBe(label);
      expect(paymentMethodLabel(method, false)).toBe(label);
    }
  });

  it('S14 a historical TRANSFER is "Transferencia sin especificar" and a new one is "Transferencia"', () => {
    expect(LEGACY_TRANSFER_LABEL).toBe('Transferencia sin especificar');
    expect(paymentMethodLabel('TRANSFER', true)).toBe('Transferencia sin especificar');
    expect(paymentMethodLabel('TRANSFER', false)).toBe('Transferencia');
    expect(paymentMethodLabel('TRANSFER', undefined)).toBe('Transferencia');
    expect(paymentMethodLabel('TRANSFER', null)).toBe('Transferencia');
  });

  it('S14 the historical mark only changes TRANSFER', () => {
    expect(paymentMethodLabel('NEQUI', true)).toBe('Nequi');
    expect(paymentMethodLabel('CASH', true)).toBe('Efectivo');
  });

  it('S1 the charge dialog offers the five methods and only the digital ones require a reference', () => {
    expect(CHARGE_METHODS).toEqual(['CASH', 'NEQUI', 'DAVIPLATA', 'TRANSFER', 'CARD']);
    expect(CHARGE_METHODS.filter(requiresReference)).toEqual(['NEQUI', 'DAVIPLATA', 'TRANSFER']);
  });
});
