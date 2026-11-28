export type PaymentMethod = 'CASH' | 'TRANSFER' | 'CARD';

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
  CASH: 'Efectivo',
  TRANSFER: 'Transferencia',
  CARD: 'Datáfono',
};

/** Ítem consolidado de una cuenta o de una factura (producto y precio iguales se suman, D46). */
export interface AccountLine {
  readonly productId: number;
  readonly productName: string;
  readonly unitPrice: number;
  readonly quantity: number;
  readonly subtotal: number;
}

/** GET /billing/open-accounts (docs/03-api.md, D46): una mesa con su cuenta por cobrar. */
export interface OpenAccount {
  readonly tableId: number;
  readonly tableNumber: number;
  readonly items: readonly AccountLine[];
  readonly total: number;
  readonly orderCount: number;
  /** Pedidos que aún no están entregados ("N sin entregar"). */
  readonly undeliveredOrders: number;
}

/** Cuerpo de POST /billing/tables/{tableId}/pay. */
export interface PayRequest {
  readonly paymentMethod: PaymentMethod;
  readonly receivedAmount?: number;
  readonly approvalCode?: string;
  readonly customerName?: string;
  readonly customerDoc?: string;
  readonly customerEmail?: string;
}

/** Factura emitida. */
export interface Bill {
  readonly id: number;
  readonly number: string;
  readonly tableId: number;
  readonly tableNumber: number;
  readonly paymentMethod: PaymentMethod;
  readonly approvalCode: string | null;
  readonly receivedAmount: number | null;
  readonly changeAmount: number | null;
  readonly total: number;
  readonly customerName: string | null;
  readonly customerDoc: string | null;
  readonly customerEmail: string | null;
  readonly cashierName: string;
  readonly createdAt: string;
  readonly lines: readonly AccountLine[];
}
