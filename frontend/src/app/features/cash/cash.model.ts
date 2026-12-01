import { paymentMethodLabel } from '../billing/payment-method';

export type CashSessionStatus = 'OPEN' | 'CLOSED';
export type CashMovementType = 'IN' | 'OUT';
export type CashResult = 'EXACT' | 'SHORT' | 'OVER';

export interface CashMovement {
  readonly id: number;
  readonly type: CashMovementType;
  readonly typeLabel: string;
  readonly amount: number;
  readonly reason: string;
  readonly userName: string;
  readonly createdAt: string;
}

export interface CashCount {
  readonly denomination: number;
  readonly quantity: number;
  readonly subtotal: number;
}

export interface CashCountInput {
  readonly denomination: number;
  readonly quantity: number;
}

/** Medios que se concilian en el arqueo (HU-32, D55, S1): el efectivo se cuenta, no se concilia. */
export type ReconciledMethod = 'TRANSFER' | 'CARD' | 'NEQUI' | 'DAVIPLATA';
/**
 * Balde de conciliación (S14): el medio más la marca histórica. `TRANSFER_LEGACY` son las transferencias anteriores a la
 * migración V15 («Transferencia sin especificar»), que se concilian aparte de las nuevas.
 */
export type ReconciliationKey = ReconciledMethod | 'TRANSFER_LEGACY';
/** Orden de los baldes en el arqueo y el cierre. */
export const RECONCILIATION_KEYS: readonly ReconciliationKey[] = [
  'CARD',
  'TRANSFER',
  'NEQUI',
  'DAVIPLATA',
  'TRANSFER_LEGACY',
];
/** Estado de una conciliación: el resultado del efectivo más `PENDING` (sin reportado). */
export type ReconciliationStatus = CashResult | 'PENDING';

/** Conciliación de un medio: esperado = facturas del turno; `reported` y `difference` son null si está pendiente. */
export interface Reconciliation {
  readonly paymentMethod: ReconciledMethod;
  /** S14: balde de las transferencias históricas; ausente = balde normal del medio. */
  readonly legacy?: boolean;
  readonly label: string;
  readonly expected: number;
  readonly reported: number | null;
  readonly difference: number | null;
  readonly result: ReconciliationStatus;
  readonly billsCount: number;
}

/** Cuerpo opcional del conteo con lo reportado por cada balde (datáfono, banco, Nequi, Daviplata); null = pendiente. */
export interface ReportedTotals {
  readonly cardReported?: number | null;
  readonly transferReported?: number | null;
  readonly nequiReported?: number | null;
  readonly daviplataReported?: number | null;
  readonly legacyTransferReported?: number | null;
}

/** Factura del turno de un medio, para revisarla una por una (CA4 de HU-32). */
export interface ReconciliationBill {
  readonly number: string;
  readonly createdAt: string;
  readonly tableNumber: number;
  /** HU-39: "Mesa N" o "Nombre · Ticket N". */
  readonly accountLabel: string;
  readonly total: number;
  readonly approvalCode: string | null;
  readonly transferReference: string | null;
}

/** GET /cash/current y respuestas de apertura, conteo y cierre (docs/03-api.md, D44). */
export interface CashSession {
  readonly id: number;
  readonly status: CashSessionStatus;
  readonly openingAmount: number;
  readonly openedAt: string;
  readonly openedByName: string;
  readonly closedAt: string | null;
  readonly closedByName: string | null;
  /** Facturas en efectivo del turno (HU-17, D46). */
  readonly cashSales: number;
  readonly cashIn: number;
  readonly cashOut: number;
  readonly expectedCash: number;
  readonly countedCash: number | null;
  readonly difference: number | null;
  readonly result: CashResult | null;
  readonly counts: readonly CashCount[];
  readonly movements: readonly CashMovement[];
  /** Datáfono, transferencias, Nequi, Daviplata y, si el turno las tiene, transferencias históricas (HU-32, D55, S14). */
  readonly reconciliations: readonly Reconciliation[];
}

export interface CashMovementRequest {
  readonly type: CashMovementType;
  readonly amount: number;
  readonly reason: string;
}

/** Denominaciones del conteo, de mayor a menor (las mismas de Proto y del backend). */
export const DENOMINATIONS: readonly number[] = [
  100_000, 50_000, 20_000, 10_000, 5_000, 2_000, 1_000, 500, 200, 100, 50,
];

/** Clave del balde de una conciliación. */
export function reconciliationKey(r: Pick<Reconciliation, 'paymentMethod' | 'legacy'>): ReconciliationKey {
  return r.legacy ? 'TRANSFER_LEGACY' : r.paymentMethod;
}

export function methodOfKey(key: ReconciliationKey): ReconciledMethod {
  return key === 'TRANSFER_LEGACY' ? 'TRANSFER' : key;
}

export function isLegacyKey(key: ReconciliationKey): boolean {
  return key === 'TRANSFER_LEGACY';
}

/** Rótulo del balde, siempre por la utilidad única de medios de pago (S14). */
export function reconciliationLabel(r: Pick<Reconciliation, 'paymentMethod' | 'legacy'>): string {
  return paymentMethodLabel(r.paymentMethod, r.legacy);
}

export const CASH_RESULT_LABELS: Record<CashResult, string> = {
  EXACT: 'Cuadre exacto',
  SHORT: 'Faltante',
  OVER: 'Sobrante',
};

export const RECONCILIATION_STATUS_LABELS: Record<ReconciliationStatus, string> = {
  PENDING: 'Pendiente',
  EXACT: 'Exacto',
  SHORT: 'Faltante',
  OVER: 'Sobrante',
};

/** Estado de una conciliación: misma regla que `CashResult.ofReconciliation` del backend. */
export function reconciliationStatusOf(reported: number | null, expected: number): ReconciliationStatus {
  return reported === null ? 'PENDING' : resultOf(reported - expected);
}

/** Resultado de una diferencia (contado - esperado): misma regla que `CashResult.of` del backend. */
export function resultOf(difference: number): CashResult {
  return difference === 0 ? 'EXACT' : difference < 0 ? 'SHORT' : 'OVER';
}
