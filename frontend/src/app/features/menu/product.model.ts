/** Tipo de control por porciones (P8): el stock se cuenta en porciones o shots enteros; null = unidades/otra unidad. */
export type PortionKind = 'PORTION' | 'SHOT';

/** Producto tal como lo devuelve GET /api/v1/products (docs/03-api.md, Menú). */
export interface Product {
  readonly id: number;
  readonly name: string;
  readonly categoryId: number;
  readonly categoryName: string;
  readonly price: number;
  /** Purchase/inventory details added by the inventory contract; optional for legacy responses. */
  readonly controlUnit?: string | null;
  readonly purchasePresentation?: string | null;
  readonly purchaseCost?: number | null;
  readonly supplier?: string | null;
  readonly description: string | null;
  readonly icon: string | null;
  readonly minStock: number;
  readonly active: boolean;
  /** Se vende en el Menú; false = insumo que solo se controla en Inventario (ausente = vendible). */
  readonly sellable?: boolean;
  /** Si Inventario controla su existencia; false = combo o producto que se vende sin stock (ausente = controla). */
  readonly tracksStock?: boolean;
  /** P8: tipo de control por porciones; ambos campos de porciones vienen juntos o ninguno. */
  readonly portionKind?: PortionKind | null;
  readonly portionsPerPresentation?: number | null;
  /** P7: el combo tiene componentes o grupos de opciones configurados (ausente = no). */
  readonly comboConfigured?: boolean;
  /** La categoría del producto es «Combos» (ausente = no). */
  readonly isCombo?: boolean;
  /** No se puede vender mientras no tenga receta; solo con tracksStock=false (ausente = false). */
  readonly requiresRecipe?: boolean;
  readonly seasonName: string | null;
  /** 'YYYY-MM-DD' o null. */
  readonly seasonUntil: string | null;
  /** Existencia vigente (0 si el producto no controla existencias). */
  readonly available: number;
  /** Estado de disponibilidad calculado por el backend (HU-03). */
  readonly state: ProductState;
  /** Verdadero solo si está activo, en temporada y con existencia vigente > 0. */
  readonly orderable: boolean;
  readonly blockReason: BlockReason | null;
}

export type ProductState = 'ON_MENU' | 'OUT_OF_STOCK' | 'OUT_OF_SEASON' | 'INACTIVE' | 'NOT_SOLD';
export type BlockReason = 'Retirado de la carta' | 'Fuera de temporada' | 'Agotado' | 'No se vende en el menú';

/** Valores del filtro `state` de GET /api/v1/products. */
export type ProductStateFilter = 'ON_MENU' | 'OUT_OF_STOCK' | 'SEASONAL' | 'OUT_OF_SEASON' | 'INACTIVE';

export interface Category {
  readonly id: number;
  readonly name: string;
  /** Optional on legacy API responses. */
  readonly description?: string | null;
  readonly active?: boolean;
}

/** Cuerpo de PUT /api/v1/products/{id}. */
export interface ProductRequest {
  readonly name: string;
  readonly categoryId: number;
  readonly price: number;
  readonly controlUnit: string;
  /** Solo Inventario envía los datos de compra; el Menú los omite y el backend conserva los guardados. */
  readonly purchasePresentation?: string;
  readonly purchaseCost?: number | null;
  readonly supplier?: string;
  readonly description: string;
  readonly icon?: string;
  /** Solo lo envía Inventario (0 = sin mínimo); el formulario de Menú lo omite y el backend conserva el valor. */
  readonly minStock?: number;
  readonly seasonName: string | null;
  readonly seasonUntil: string | null;
  readonly sellable?: boolean;
  readonly tracksStock?: boolean;
  /** Ausente/null = el backend conserva el valor guardado. */
  readonly requiresRecipe?: boolean;
  /** P8: con tipo informado el backend fija la unidad de control («Porción»/«Shot»). */
  readonly portionKind?: PortionKind | null;
  readonly portionsPerPresentation?: number | null;
}

/** Cuerpo de POST /api/v1/products: además puede traer el lote inicial (CA4). */
export interface CreateProductRequest extends ProductRequest {
  readonly initialLot?: { readonly quantity: number; readonly expiresOn: string };
}

export interface ProductQuery {
  readonly q: string;
  readonly categoryId: number | null;
  readonly state?: ProductStateFilter | null;
  /** true = solo vendibles (Menú, pedidos); false = solo insumos; null/ausente = todos (Inventario). */
  readonly sellable?: boolean | null;
  /** true = solo productos que controlan existencias (selectores de Inventario); null/ausente = todos. */
  readonly tracksStock?: boolean | null;
  readonly page: number;
  readonly size: number;
}
