import { PaymentMethod } from './billing.model';

/** S14: `TRANSFER` cobrado antes de la migración V15, cuando no se sabe si fue Nequi, Daviplata u otro banco. */
export const LEGACY_TRANSFER_LABEL = 'Transferencia sin especificar';

const LABELS: Record<PaymentMethod, string> = {
  CASH: 'Efectivo',
  NEQUI: 'Nequi',
  DAVIPLATA: 'Daviplata',
  TRANSFER: 'Transferencia',
  CARD: 'Datáfono',
};

/** Medios que se ofrecen al cobrar, en el orden del diálogo. */
export const CHARGE_METHODS: readonly PaymentMethod[] = ['CASH', 'NEQUI', 'DAVIPLATA', 'TRANSFER', 'CARD'];

/**
 * Única fuente de rótulos de medios de pago (cobro, facturas, tirilla, caja, arqueo, conciliación e informes). La
 * marca histórica solo cambia el rótulo de `TRANSFER`; los demás medios la ignoran.
 */
export function paymentMethodLabel(method: PaymentMethod, legacyTransfer: boolean | null | undefined = false): string {
  return method === 'TRANSFER' && legacyTransfer ? LEGACY_TRANSFER_LABEL : LABELS[method];
}

/** Medios que exigen la referencia del pago digital (`transferReference` en la API). */
export function requiresReference(method: PaymentMethod): boolean {
  return method === 'TRANSFER' || method === 'NEQUI' || method === 'DAVIPLATA';
}
