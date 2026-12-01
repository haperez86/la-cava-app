/** Medios de pago independientes (S1): Nequi y Daviplata no son transferencias. Los rótulos: `payment-method.ts`. */
export type PaymentMethod = 'CASH' | 'NEQUI' | 'DAVIPLATA' | 'TRANSFER' | 'CARD';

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
  /** Solo en cuentas de cliente (HU-35, D61): nombre y ticket; `tableNumber` es 0 en ellas. */
  readonly customerName?: string | null;
  readonly ticketNumber?: number | null;
  /** Solo en el cliente: texto ya armado cuando la cuenta se consolida desde el detalle (no viene de la API). */
  readonly label?: string;
}

/** HU-37 CA4: "Nombre · Ticket N" para una cuenta de cliente y "Mesa N" para una mesa fija. */
export function accountLabel(
  account: Pick<OpenAccount, 'tableNumber' | 'customerName' | 'ticketNumber' | 'label'>,
): string {
  if (account.label) {
    return account.label;
  }
  const name = account.customerName?.trim();
  if (name && account.ticketNumber) {
    return `${name} · Ticket ${account.ticketNumber}`;
  }
  return `Mesa ${account.tableNumber}`;
}

/** Cuerpo de POST /billing/tables/{tableId}/pay. */
export interface PayRequest {
  readonly paymentMethod: PaymentMethod;
  readonly receivedAmount?: number;
  readonly approvalCode?: string;
  /** Referencia del pago digital: obligatoria con `TRANSFER`, `NEQUI` y `DAVIPLATA` (HU-32, D55, S1). */
  readonly transferReference?: string;
  readonly customerName?: string;
  readonly customerDoc?: string;
  readonly customerEmail?: string;
}

/** Datos del negocio del encabezado de la factura (`app.business.*`, D47). */
export interface BusinessInfo {
  readonly name: string;
  readonly tagline: string;
  readonly nit: string;
  readonly address: string;
  readonly phone: string;
}

/** Fila de GET /billing/bills (D47). */
export interface BillSummary {
  readonly number: string;
  readonly tableNumber: number;
  /** HU-39: "Mesa N" o "Nombre · Ticket N" (cuenta de cliente). */
  readonly accountLabel: string;
  readonly paymentMethod: PaymentMethod;
  /** S14: `TRANSFER` anterior a la migración V15 («Transferencia sin especificar»); ausente = no. */
  readonly legacyTransfer?: boolean;
  readonly total: number;
  readonly cashierName: string | null;
  readonly customerName: string | null;
  readonly createdAt: string;
}

/** Factura completa para imprimir (respuesta del cobro y de GET /billing/bills/{number}, spec §7). */
export interface Bill {
  readonly id: number;
  readonly number: string;
  readonly tableId: number;
  readonly tableNumber: number;
  /** HU-39: "Mesa N" o "Nombre · Ticket N" (cuenta de cliente). */
  readonly accountLabel: string;
  readonly paymentMethod: PaymentMethod;
  /** S14: `TRANSFER` anterior a la migración V15 («Transferencia sin especificar»); ausente = no. */
  readonly legacyTransfer?: boolean;
  readonly approvalCode: string | null;
  /** Referencia bancaria de una factura por transferencia (HU-32); ausente en facturas anteriores. */
  readonly transferReference?: string | null;
  readonly receivedAmount: number | null;
  readonly changeAmount: number | null;
  readonly total: number;
  readonly customerName: string | null;
  readonly customerDoc: string | null;
  readonly customerEmail: string | null;
  readonly cashierName: string;
  readonly createdAt: string;
  readonly lines: readonly AccountLine[];
  /** Meseros de los pedidos facturados. */
  readonly waiterNames: readonly string[];
  readonly business: BusinessInfo;
}
