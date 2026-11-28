/** Respuesta de GET /api/v1/reports/dashboard (LCV-HU-19, D48). */
export interface Dashboard {
  readonly salesToday: { readonly total: number; readonly bills: number };
  readonly activeOrders: { readonly count: number; readonly ready: number };
  readonly occupiedTables: { readonly occupied: number; readonly total: number };
  readonly receivable: { readonly total: number; readonly tables: number };
  /** Solo Administrador: el cajero no recibe la clave. */
  readonly admin?: DashboardAdmin;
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
