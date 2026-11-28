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

/** GET /cash/current y respuestas de apertura, conteo y cierre (docs/03-api.md, D44). */
export interface CashSession {
  readonly id: number;
  readonly status: CashSessionStatus;
  readonly openingAmount: number;
  readonly openedAt: string;
  readonly openedByName: string;
  readonly closedAt: string | null;
  readonly closedByName: string | null;
  /** Facturas en efectivo del turno (0 hasta HU-17). */
  readonly cashSales: number;
  readonly cashIn: number;
  readonly cashOut: number;
  readonly expectedCash: number;
  readonly countedCash: number | null;
  readonly difference: number | null;
  readonly result: CashResult | null;
  readonly counts: readonly CashCount[];
  readonly movements: readonly CashMovement[];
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

export const CASH_RESULT_LABELS: Record<CashResult, string> = {
  EXACT: 'Cuadre exacto',
  SHORT: 'Faltante',
  OVER: 'Sobrante',
};

/** Resultado de una diferencia (contado - esperado): misma regla que `CashResult.of` del backend. */
export function resultOf(difference: number): CashResult {
  return difference === 0 ? 'EXACT' : difference < 0 ? 'SHORT' : 'OVER';
}
