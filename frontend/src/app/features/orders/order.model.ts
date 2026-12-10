/** Estados del pedido (especificación §3.2). En HU-10 solo se crea en `PENDING`. */
export type OrderStatus = 'PENDING' | 'IN_PREPARATION' | 'READY' | 'DELIVERED' | 'CANCELLED' | 'CLOSED';

/** Texto de la pill de cada estado (siempre con texto, nunca solo color). */
export const ORDER_STATUS_LABEL: Readonly<Record<OrderStatus, string>> = {
  PENDING: 'Pendiente',
  IN_PREPARATION: 'En preparación',
  READY: 'Listo',
  DELIVERED: 'Entregado',
  CANCELLED: 'Cancelado',
  CLOSED: 'Cerrado',
};

/** Clase de pill del skill lacava-design para cada estado. */
export const ORDER_STATUS_PILL: Readonly<Record<OrderStatus, string>> = {
  PENDING: 'busy',
  IN_PREPARATION: 'busy',
  READY: 'ready',
  DELIVERED: '',
  CANCELLED: 'danger',
  CLOSED: '',
};

/** Opción elegida en un grupo de un combo (P7), tal como la devuelve el pedido y el tablero de preparación. */
export interface OrderItemSelection {
  readonly groupName: string;
  readonly productId: number;
  readonly productName: string;
}

export interface OrderItem {
  readonly id: number;
  readonly productId: number;
  readonly productName: string;
  readonly unitPrice: number;
  readonly quantity: number;
  readonly note: string | null;
  readonly subtotal: number;
  /** P7: selecciones del combo; vacía o ausente si el ítem no es un combo con grupos. */
  readonly selections?: readonly OrderItemSelection[];
}

/** Respuesta de POST /api/v1/orders (201) y pedidos de la cuenta de la mesa. */
export interface Order {
  readonly id: number;
  readonly tableId: number;
  readonly tableNumber: number;
  /** "Mesa N" o "Nombre · Ticket N" (HU-38); ausente en respuestas antiguas. */
  readonly accountLabel?: string;
  readonly waiterId: number;
  readonly waiterName: string;
  readonly status: OrderStatus;
  readonly note: string | null;
  readonly createdAt: string;
  readonly items: readonly OrderItem[];
  readonly total: number;
  /** Motivo y fecha de la cancelación (HU-11, D39); `null` o ausentes si el pedido no está cancelado. */
  readonly cancelReason?: string | null;
  readonly cancelledAt?: string | null;
  /** Marcas de preparación (HU-12, D40): `null` o ausentes hasta que el pedido pasa por ese estado. */
  readonly startedAt?: string | null;
  readonly readyAt?: string | null;
}

/** Filtro de estado del listado; `null` = todos. */
export type OrderStatusFilter = OrderStatus | null;

/** Respuesta de GET /api/v1/orders/summary: contadores con los mismos `q` e ignorando el estado (D39). */
export interface OrderSummary {
  readonly all: number;
  readonly PENDING: number;
  readonly IN_PREPARATION: number;
  readonly READY: number;
  readonly DELIVERED: number;
  readonly CLOSED: number;
  readonly CANCELLED: number;
}

/** Pills del listado, en orden: clave del contador y estado que filtran. */
export const ORDER_STATUS_FILTERS: readonly {
  readonly key: keyof OrderSummary;
  readonly status: OrderStatusFilter;
  readonly label: string;
}[] = [
  { key: 'all', status: null, label: 'Todos' },
  { key: 'PENDING', status: 'PENDING', label: 'Pendientes' },
  { key: 'IN_PREPARATION', status: 'IN_PREPARATION', label: 'En preparación' },
  { key: 'READY', status: 'READY', label: 'Listos' },
  { key: 'DELIVERED', status: 'DELIVERED', label: 'Entregados' },
  { key: 'CLOSED', status: 'CLOSED', label: 'Cerrados' },
  { key: 'CANCELLED', status: 'CANCELLED', label: 'Cancelados' },
];

/** Parámetros de GET /api/v1/orders. */
export interface OrderQuery {
  readonly status: OrderStatusFilter;
  readonly q: string;
  readonly page: number;
  readonly size: number;
  /** Rango inclusivo 'AAAA-MM-DD' en hora de Bogotá (el backend lo aplica); vacío o ausente = sin ese límite. */
  readonly from?: string;
  readonly to?: string;
}

/** Rango de fechas del listado y de los contadores de pedidos. */
export interface OrderDateRange {
  readonly from?: string;
  readonly to?: string;
}

export interface CreateOrderItem {
  readonly productId: number;
  readonly quantity: number;
  readonly note?: string;
  /** P7: una opción por grupo del combo; se envía solo cuando existen. */
  readonly selections?: readonly { readonly groupId: number; readonly productId: number }[];
}

/** Respuesta de GET /api/v1/combos/{productId}/options (P7): solo opciones activas. */
export interface ComboOptions {
  readonly productId: number;
  readonly name: string;
  readonly components: readonly { readonly productId: number; readonly name: string; readonly quantity: number }[];
  readonly groups: readonly {
    readonly id: number;
    readonly name: string;
    readonly options: readonly { readonly productId: number; readonly name: string; readonly orderable: boolean }[];
  }[];
}

/**
 * Cuerpo de POST /api/v1/orders. El mesero envía `tableCode` (comprobante `tablePass` de `resolve`, D37) y no
 * `waiterId`; el cajero y el administrador envían `waiterId` (D38).
 */
export interface CreateOrderRequest {
  readonly tableId: number;
  readonly waiterId?: number;
  readonly items: readonly CreateOrderItem[];
  readonly note?: string;
  readonly tableCode?: string;
}

/** Fila de GET /api/v1/users/waiters (A, C). */
export interface Waiter {
  readonly id: number;
  readonly fullName: string;
}
