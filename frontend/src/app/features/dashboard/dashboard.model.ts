import { OrderStatus } from '../orders/order.model';
import { DiningTable } from '../tables/tables.model';

/** Respuesta de GET /api/v1/reports/dashboard (LCV-HU-19, D48). */
export interface Dashboard {
  readonly salesToday: { readonly total: number; readonly bills: number };
  readonly activeOrders: { readonly count: number; readonly ready: number };
  readonly occupiedTables: { readonly occupied: number; readonly total: number };
  readonly receivable: { readonly total: number; readonly tables: number };
  /** Primeras 8 mesas con su estado (demo: "Estado de las mesas"). */
  readonly tables: readonly DiningTable[];
  /** Últimos 6 pedidos, del más reciente al más antiguo (demo: "Actividad reciente"). */
  readonly activity: readonly DashboardActivity[];
  /** Solo Administrador: el cajero no recibe la clave. */
  readonly admin?: DashboardAdmin;
}

/** Pedido resumido del bloque de actividad; sin ítems. */
export interface DashboardActivity {
  readonly id: number;
  readonly tableNumber: number;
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
