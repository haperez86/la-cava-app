import { OrderStatus } from '../orders/order.model';
import { CustomerTab } from '../tables/tables.model';

/** Respuesta de GET /api/v1/reports/dashboard (LCV-HU-19, D48). */
export interface Dashboard {
  readonly salesToday: { readonly total: number; readonly bills: number };
  readonly activeOrders: { readonly count: number; readonly ready: number };
  /** HU-38 (D65): cuentas de cliente abiertas y cuántas tienen un pedido Listo. */
  readonly openAccounts: { readonly count: number; readonly ready: number };
  readonly receivable: { readonly total: number; readonly accounts: number };
  /** Cuentas de cliente abiertas por ticket (reemplaza el estado de las mesas). */
  readonly accounts: readonly CustomerTab[];
  /** Últimos 6 pedidos, del más reciente al más antiguo (demo: "Actividad reciente"). */
  readonly activity: readonly DashboardActivity[];
  /** Solo Administrador: el cajero no recibe la clave. */
  readonly admin?: DashboardAdmin;
}

/** Pedido resumido del bloque de actividad; sin ítems. */
export interface DashboardActivity {
  readonly id: number;
  /** "Mesa N" o "Nombre · Ticket N". */
  readonly account: string;
  readonly waiterName: string;
  readonly createdAt: string;
  readonly status: OrderStatus;
  readonly total: number;
}

export interface DashboardAdmin {
  /** null si el mes en curso no tiene ventas. */
  readonly topProduct: TopProduct | null;
  readonly outOfStock: number;
  readonly expiring: number;
  readonly expired: number;
}

export interface TopProduct {
  readonly productId: number;
  readonly name: string;
  readonly units: number;
  readonly value: number;
}
