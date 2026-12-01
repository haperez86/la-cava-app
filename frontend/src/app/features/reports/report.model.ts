import { PaymentMethod } from '../billing/billing.model';

/** Periodo del informe: `month` es 'AAAA-MM' si es un mes completo y null si es un rango libre (D49). */
export interface ReportPeriod {
  readonly month: string | null;
  readonly from: string;
  readonly to: string;
}

export interface TopProduct {
  readonly productId: number;
  readonly name: string;
  readonly units: number;
  readonly value: number;
}

/**
 * Facturas del periodo con ese medio de pago; siempre vienen los cinco medios y, solo si el periodo las tiene, las
 * `TRANSFER` anteriores a la migración V15 en su propio renglón (`legacyTransfer`, S14).
 */
export interface PaymentSummary {
  readonly paymentMethod: PaymentMethod;
  readonly legacyTransfer?: boolean;
  readonly bills: number;
  readonly total: number;
}

/** Fila del detalle de cuentas: una factura del periodo, de la más reciente a la más antigua. */
export interface ReportBill {
  readonly number: string;
  readonly createdAt: string;
  readonly tableNumber: number;
  /** HU-39: "Mesa N" o "Nombre · Ticket N". */
  readonly accountLabel: string;
  readonly cashierName: string;
  readonly paymentMethod: PaymentMethod;
  readonly legacyTransfer?: boolean;
  readonly total: number;
}

/** GET /reports/monthly (docs/03-api.md, D49). */
export interface MonthlyReport {
  readonly period: ReportPeriod;
  readonly orders: number;
  readonly consumption: number;
  readonly collected: number;
  readonly receivable: number;
  readonly topProducts: readonly TopProduct[];
  readonly paymentMethods: readonly PaymentSummary[];
  readonly bills: readonly ReportBill[];
}

/** Parámetros del informe: un mes o, si vienen `from` y `to`, un rango libre que lo reemplaza. */
export interface ReportQuery {
  readonly month: string;
  readonly from: string;
  readonly to: string;
}
