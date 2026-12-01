import { HttpErrorResponse } from '@angular/common/http';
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
  /** S16: observaciones del arqueo (opcionales, máx. 500). */
  readonly observations?: string | null;
  readonly countSavedAt?: string | null;
  /** S16: cambió lo esperado después de guardar el conteo; hay que reconfirmarlo antes de cerrar. */
  readonly countStale?: boolean;
  readonly staleChanges?: readonly StaleChange[];
  /** S16: cuentas con pedidos abiertos sin cobrar (solo con el turno abierto). */
  readonly openAccounts?: OpenAccountsSummary | null;
  /** S16: cuentas que quedaron abiertas al cerrar con confirmación; null si no había o el turno es anterior a V16. */
  readonly closedWithOpenAccounts?: OpenAccountsSummary | null;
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

/** Cuentas abiertas aún sin cobrar: cuántas y su valor (S16). */
export interface OpenAccountsSummary {
  readonly count: number;
  readonly total: number;
}

/** Qué cambió desde que se guardó el conteo: efectivo (`CASH_*`) o un balde digital; totales en pesos (S16). */
export interface StaleChange {
  readonly key: string;
  readonly label: string;
  readonly before: number;
  readonly now: number;
}

/** Medios facturados en un turno del historial. `legacy` = transferencias históricas sin especificar. */
export type BilledMethod = 'CASH' | 'TRANSFER' | 'CARD' | 'NEQUI' | 'DAVIPLATA';

export interface MethodTotal {
  readonly paymentMethod: BilledMethod;
  readonly legacy: boolean;
  readonly label: string;
  readonly total: number;
  readonly billsCount: number;
}

/** Fila del historial de turnos (GET /cash/sessions). En turnos anteriores a V16 lo nuevo llega null. */
export interface CashSessionSummary {
  readonly id: number;
  readonly status: CashSessionStatus;
  readonly openedAt: string;
  readonly openedByName: string;
  readonly closedAt: string | null;
  readonly closedByName: string | null;
  readonly openingAmount: number;
  readonly expectedCash: number;
  readonly countedCash: number | null;
  readonly difference: number | null;
  readonly result: CashResult | null;
  readonly observations: string | null;
  readonly closedWithOpenAccounts: OpenAccountsSummary | null;
  readonly totalsByMethod: readonly MethodTotal[];
}

/** GET /cash/sessions/{id}: el turno completo y lo facturado por medio. */
export interface CashSessionDetail {
  readonly session: CashSession;
  readonly totalsByMethod: readonly MethodTotal[];
}

/** Movimiento del historial de todos los turnos (GET /cash/history); solo lectura. */
export interface CashHistoryMovement {
  readonly id: number;
  readonly sessionId: number;
  readonly type: CashMovementType;
  readonly typeLabel: string;
  readonly amount: number;
  readonly reason: string;
  readonly userName: string;
  readonly createdAt: string;
}

export const COUNT_STALE_CODE = 'COUNT_STALE';
export const OPEN_ACCOUNTS_CODE = 'OPEN_ACCOUNTS_CONFIRMATION_REQUIRED';
export const OBSERVATIONS_MAX = 500;
export const OBSERVATIONS_TOO_LONG = 'Las observaciones admiten máximo 500 caracteres.';

/** Código de negocio (`code`) de un ProblemDetail 409 del cierre, si lo hay. */
export function problemCode(error: unknown): string | null {
  if (error instanceof HttpErrorResponse && error.error && typeof error.error === 'object') {
    const code = (error.error as { code?: unknown }).code;
    return typeof code === 'string' ? code : null;
  }
  return null;
}

/** Medio facturado en un turno → medio de pago de la utilidad de rótulos (S14). */
export function billedMethodLabel(total: Pick<MethodTotal, 'paymentMethod' | 'legacy'>): string {
  return paymentMethodLabel(total.paymentMethod, total.legacy);
}
