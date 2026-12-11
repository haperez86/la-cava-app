import { PortionKind } from '../menu/product.model';

/** Estado de un lote (D32). */
export type LotStatus = 'ACTIVE' | 'EXPIRING' | 'EXPIRED' | 'CONSUMED';

/** Lote tal como lo devuelve POST /api/v1/inventory/lots (docs/03-api.md, Inventario). */
export interface Lot {
  readonly id: number;
  readonly productId: number;
  readonly productName: string;
  readonly quantityReceived: number;
  readonly quantityAvailable: number;
  /** 'YYYY-MM-DD'. */
  readonly expiresOn: string;
  readonly seasonName: string | null;
  readonly receivedAt: string;
  readonly status: LotStatus;
}

/** Cuerpo de POST /api/v1/inventory/lots (LCV-HU-04). Exactamente uno de `quantity` o `presentations` (P8). */
export interface LotInRequest {
  readonly productId: number;
  /** Cantidad suelta en la unidad del producto (porciones o shots si aplica). */
  readonly quantity?: number;
  /** Presentaciones completas; el backend registra `presentations × portionsPerPresentation`. */
  readonly presentations?: number;
  readonly expiresOn: string;
  readonly seasonName: string | null;
  readonly reason: string;
}

/** Lo que el selector de productos necesita de GET /api/v1/products. */
export interface ProductOption {
  readonly id: number;
  readonly name: string;
  readonly seasonName: string | null;
  /** Solo los activos se ofrecen en los selectores de entrada y salida. */
  readonly active: boolean;
}

/** Producto del selector con su existencia vigente (`available` de GET /api/v1/products). */
export interface StockProductOption extends ProductOption {
  readonly available: number;
  /** P8: tipo y razón de porciones/shots; nulos o ausentes si el producto se controla por unidades. */
  readonly portionKind?: PortionKind | null;
  readonly portionsPerPresentation?: number | null;
}

/** Magnitudes distintas de un producto por porciones/shots (P8); todas derivadas del saldo, sin costos. */
export interface PortionAmounts {
  readonly kind: PortionKind;
  /** Texto informativo de compra, p. ej. «500 gr». */
  readonly purchasePresentation: string | null;
  readonly portionsPerPresentation: number;
  /** Presentaciones completas equivalentes (piso). */
  readonly presentationsAvailable: number;
  /** Resto suelto de la presentación abierta. */
  readonly looseQuantity: number;
  /** Porciones o shots disponibles. */
  readonly available: number;
}

/**
 * Cuatro magnitudes de un producto por porciones/shots; null si el producto no usa porciones. Usa las derivadas
 * por el backend si vienen; si no, las calcula del saldo (mismo piso y resto).
 */
export function portionFigures(source: {
  readonly available: number;
  readonly portionKind?: PortionKind | null;
  readonly portionsPerPresentation?: number | null;
  readonly purchasePresentation?: string | null;
  readonly presentationsAvailable?: number | null;
  readonly looseQuantity?: number | null;
}): PortionAmounts | null {
  const kind = source.portionKind;
  const ratio = source.portionsPerPresentation;
  if (!kind || !ratio || ratio <= 0) return null;
  return {
    kind,
    purchasePresentation: source.purchasePresentation?.trim() || null,
    portionsPerPresentation: ratio,
    presentationsAvailable: source.presentationsAvailable ?? Math.floor(source.available / ratio),
    looseQuantity: source.looseQuantity ?? source.available % ratio,
    available: source.available,
  };
}

/** Tipo de salida configurable (HU-25, D53, D58): GET /api/v1/inventory/output-types. */
export interface OutputType {
  readonly id: number;
  readonly name: string;
  readonly active: boolean;
}

/** Tipos fijos de movimientos de salida anteriores a D53; se conservan solo para el historial. */
export type LegacyOutputType = 'WASTE_OUT' | 'DAMAGED_OUT' | 'INTERNAL_USE_OUT' | 'ADJUSTMENT_OUT';

/** Cuerpo de POST /api/v1/inventory/outputs (LCV-HU-05 CA2). */
export interface OutputRequest {
  readonly productId: number;
  readonly quantity: number;
  readonly outputTypeId: number;
  readonly note: string;
}

/** Cantidad tomada de un lote por el consumo FEFO (LCV-HU-05 CA1). */
export interface ConsumedLot {
  readonly lotId: number;
  /** 'YYYY-MM-DD'. */
  readonly expiresOn: string;
  readonly quantity: number;
}

/** Respuesta de POST /api/v1/inventory/outputs. */
export interface OutputResult {
  readonly productId: number;
  readonly productName: string;
  readonly type: 'MANUAL_OUT';
  readonly outputTypeId: number;
  readonly outputTypeName: string;
  readonly quantity: number;
  readonly consumed: readonly ConsumedLot[];
  readonly available: number;
}

/** Respuesta de POST /api/v1/inventory/expired/write-off (LCV-HU-05 CA3). */
export interface WriteOffResult {
  readonly lots: number;
  readonly units: number;
}

// ---------------------------------------------------------------------------------------------------------------
// LCV-HU-06 · Vista de inventario y alertas (D34)
// ---------------------------------------------------------------------------------------------------------------

/** Estado de una fila de inventario, con prioridad OUT_OF_SEASON → OUT → LOW → EXPIRING → AVAILABLE (D34). */
export type InventoryState = 'AVAILABLE' | 'LOW' | 'OUT' | 'EXPIRING' | 'OUT_OF_SEASON';

/** Fila de GET /api/v1/inventory. */
export interface InventoryRow {
  readonly productId: number;
  readonly name: string;
  readonly icon: string | null;
  readonly categoryId: number;
  readonly categoryName: string;
  readonly seasonName: string | null;
  /** 'YYYY-MM-DD'. */
  readonly seasonUntil: string | null;
  readonly available: number;
  readonly minStock: number;
  /** 'YYYY-MM-DD' del próximo lote vigente que vence. */
  readonly nextExpiresOn: string | null;
  /** Días hasta `nextExpiresOn`, calculados por el backend con su `Clock`. */
  readonly daysToExpiry: number | null;
  readonly expiredUnits: number;
  readonly state: InventoryState;
  readonly hasExpired: boolean;
  readonly active?: boolean;
  /** P8: nulos o ausentes si el producto no usa porciones/shots. */
  readonly portionKind?: PortionKind | null;
  readonly portionsPerPresentation?: number | null;
  readonly presentationsAvailable?: number | null;
  readonly looseQuantity?: number | null;
}

/** Respuesta de GET /api/v1/inventory/summary (CA1) con las temporadas del filtro. */
export interface InventorySummary {
  readonly outOfStock: number;
  readonly lowStock: number;
  readonly expiring: number;
  readonly expiredUnits: number;
  readonly seasons: readonly string[];
}

/** Categoría para el filtro (GET /api/v1/categories). */
export interface CategoryOption {
  readonly id: number;
  readonly name: string;
  readonly description?: string | null;
  readonly active?: boolean;
}

/** Tipos de movimiento de inventario. */
export type MovementType =
  | 'LOT_IN'
  | 'SALE'
  | 'ORDER_CANCEL_RETURN'
  | 'EXPIRED_WRITE_OFF'
  | 'MANUAL_OUT'
  | 'ADJUSTMENT'
  | 'ADJUSTMENT_IN'
  | LegacyOutputType;

/** Movimiento de GET /api/v1/inventory/movements (más reciente primero). */
export interface Movement {
  readonly id: number;
  /** Instante ISO-8601. */
  readonly createdAt: string;
  readonly productId: number;
  readonly productName: string;
  readonly lotId: number | null;
  readonly type: MovementType;
  /** Nombre del tipo de salida configurable (solo `MANUAL_OUT`; null en el resto). */
  readonly outputTypeName?: string | null;
  /** Con signo: positiva entra, negativa sale. */
  readonly quantity: number;
  readonly note: string | null;
  readonly orderId: number | null;
  readonly userName: string | null;
  /** Present on the extended history endpoint; optional for older movements returned by legacy clients. */
  readonly previousStock?: number;
  readonly newStock?: number;
  readonly origin?: string;
}

/** Body of POST /api/v1/inventory/adjustments; expiry exists only for a positive delta. */
export interface AdjustmentRequest {
  readonly productId: number;
  readonly countedStock: number;
  readonly reason: string;
  readonly expiresOn?: string;
}

/** Filtros del historial; los comparten el listado y el resumen (GET /inventory/movements[/summary]). */
export interface MovementFilters {
  readonly q: string;
  readonly type: MovementType | null;
  /** Tipo de salida configurable (D58); solo tiene sentido con `MANUAL_OUT`. */
  readonly outputTypeId?: number | null;
  readonly from: string;
  readonly to: string;
}

export interface MovementQuery extends MovementFilters {
  readonly page: number;
  readonly size: number;
  readonly includeInactive?: boolean;
}

/** Respuesta de GET /api/v1/inventory/movements/summary con los mismos filtros del listado. */
export interface MovementSummary {
  readonly entries: number;
  readonly exits: number;
  readonly adjustments: number;
  readonly total: number;
}

/** Etiquetas en español de cada tipo de movimiento (CA4). */
export const MOVEMENT_LABELS: Readonly<Record<MovementType, string>> = {
  LOT_IN: 'Entrada',
  SALE: 'Venta',
  ORDER_CANCEL_RETURN: 'Devolución por cancelación',
  MANUAL_OUT: 'Salida',
  WASTE_OUT: 'Merma',
  DAMAGED_OUT: 'Producto dañado',
  INTERNAL_USE_OUT: 'Consumo interno',
  ADJUSTMENT_OUT: 'Ajuste',
  ADJUSTMENT_IN: 'Ajuste',
  EXPIRED_WRITE_OFF: 'Baja por vencimiento',
  ADJUSTMENT: 'Ajuste',
};

/** Opción del filtro de tipo: `key` es el valor del `<select>`; `type` y `outputTypeId` son lo que se envía. */
export interface MovementFilterOption {
  readonly key: string;
  readonly label: string;
  readonly type: MovementType | null;
  readonly outputTypeId: number | null;
}

const OUTPUT_TYPE_KEY = 'OUTPUT_TYPE:';

/**
 * `OutputType` no trae indicador de sistema/legado: el tipo «Ajuste» heredado (migración V9) se identifica por su
 * nombre normalizado (sin tildes, mayúsculas ni espacios sobrantes). Ya está cubierto por el filtro `ADJUSTMENT`.
 */
function isLegacyAdjustmentType(outputType: OutputType): boolean {
  const normalized = outputType.name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .trim()
    .toLowerCase();
  return normalized === 'ajuste';
}

/**
 * Opciones del filtro de tipo, en orden: todos, entrada, ajuste (virtual: al alza o a la baja, incluye los
 * legados), salida manual (todas), una por cada tipo de salida configurable (`outputTypeId`, sin el «Ajuste»
 * legado), venta directa, devolución y baja por vencimiento.
 */
export function movementFilterOptions(outputTypes: readonly OutputType[]): readonly MovementFilterOption[] {
  const fixed = (type: MovementType | null, label: string): MovementFilterOption => ({
    key: type ?? '',
    label,
    type,
    outputTypeId: null,
  });
  return [
    fixed(null, 'Todos los tipos'),
    fixed('LOT_IN', 'Entrada'),
    fixed('ADJUSTMENT', 'Ajuste'),
    fixed('MANUAL_OUT', 'Salida manual (todas)'),
    ...outputTypes
      .filter((outputType) => !isLegacyAdjustmentType(outputType))
      .map((outputType) => ({
        key: `${OUTPUT_TYPE_KEY}${outputType.id}`,
        label: outputType.active ? outputType.name : `${outputType.name} (inactivo)`,
        type: 'MANUAL_OUT' as MovementType,
        outputTypeId: outputType.id,
      })),
    fixed('SALE', 'Venta directa'),
    fixed('ORDER_CANCEL_RETURN', 'Devolución por cancelación'),
    fixed('EXPIRED_WRITE_OFF', 'Baja por vencimiento'),
  ];
}

/** Etiquetas de `origin` (D58 y anteriores); un origen desconocido nunca se muestra crudo. */
const ORIGIN_LABELS: Readonly<Record<string, string>> = {
  INITIAL_STOCK: 'Existencia inicial',
  INVENTORY: 'Inventario manual',
  ORDERS: 'Pedido / venta',
  MANUAL: 'Manual',
  ORDER: 'Pedido',
  OPENING: 'Apertura',
  ADJUSTMENT: 'Ajuste',
  LEGACY: 'Histórico',
};

export const UNKNOWN_ORIGIN_LABEL = 'Otro';
export const INITIAL_STOCK_NOTE = 'Existencia inicial al crear el producto';

/** Texto de la columna «Origen»: con pedido asociado conserva el identificador («Pedido #12») para auditoría. */
export function movementOriginLabel(move: Pick<Movement, 'origin' | 'orderId'>): string {
  const base = move.origin ? ORIGIN_LABELS[move.origin] : undefined;
  if (move.orderId !== null && move.orderId !== undefined && (move.origin === 'ORDERS' || move.origin === 'ORDER')) {
    return `Pedido #${move.orderId}`;
  }
  return base ?? UNKNOWN_ORIGIN_LABEL;
}

/** Motivo visible: el guardado, la referencia al pedido o, en la existencia inicial, el texto de la demo (solo UI). */
export function movementNote(move: Pick<Movement, 'note' | 'origin' | 'orderId'>): string {
  if (move.note) return move.note;
  if (move.origin === 'INITIAL_STOCK') return INITIAL_STOCK_NOTE;
  return move.orderId === null || move.orderId === undefined ? '—' : `Pedido #${move.orderId}`;
}

/** Etiqueta de un movimiento: para salidas manuales, el nombre del tipo; para los viejos, la etiqueta histórica. */
export function movementLabel(move: Pick<Movement, 'type' | 'outputTypeName'>): string {
  return (move.type === 'MANUAL_OUT' && move.outputTypeName) || MOVEMENT_LABELS[move.type];
}

/** Pill de un estado: texto (el color nunca es la única señal) y variante de estilo. */
export interface PillStyle {
  readonly label: string;
  readonly tone: '' | 'busy' | 'danger' | 'season' | 'neutral';
}

/** Pill de cada estado de lote (CA4), con los textos de la demo. */
export const LOT_STATUS_PILLS: Readonly<Record<LotStatus, PillStyle>> = {
  ACTIVE: { label: 'Vigente', tone: '' },
  EXPIRING: { label: 'Vence pronto', tone: 'busy' },
  EXPIRED: { label: 'Vencido', tone: 'danger' },
  CONSUMED: { label: 'Consumido', tone: 'neutral' },
};

/** Tono visual de un tipo de movimiento (clases `movement-in|out|sale|adjust` de la demo). */
export type MovementTone = 'in' | 'out' | 'sale' | 'adjust';

export function movementTone(type: MovementType): MovementTone {
  switch (type) {
    case 'LOT_IN':
    case 'ORDER_CANCEL_RETURN':
      return 'in';
    case 'SALE':
      return 'sale';
    case 'ADJUSTMENT':
    case 'ADJUSTMENT_IN':
    case 'ADJUSTMENT_OUT':
      return 'adjust';
    case 'MANUAL_OUT':
    case 'WASTE_OUT':
    case 'DAMAGED_OUT':
    case 'INTERNAL_USE_OUT':
    case 'EXPIRED_WRITE_OFF':
      return 'out';
  }
}

/** Color de la cantidad: ajuste en ámbar; el resto verde si suma y rojo si resta. */
export function quantityTone(move: Pick<Movement, 'type' | 'quantity'>): MovementTone {
  if (movementTone(move.type) === 'adjust') return 'adjust';
  return move.quantity >= 0 ? 'in' : 'out';
}

/** Cantidad de un movimiento con signo: "+12" o "−3" (signo menos tipográfico). */
export function signedQuantity(quantity: number): string {
  return quantity > 0 ? `+${quantity}` : quantity < 0 ? `−${Math.abs(quantity)}` : '0';
}
