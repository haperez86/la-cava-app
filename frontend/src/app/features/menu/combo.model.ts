/** Componente fijo de un combo: un producto vendible y su cantidad entera (P7). */
export interface ComboComponent {
  readonly productId: number;
  readonly productName: string;
  readonly quantity: number;
}

/** Opción de un grupo: un producto entre los que el cliente elige uno al pedir. */
export interface ComboOption {
  readonly productId: number;
  readonly productName: string;
  readonly active: boolean;
}

export interface ComboGroup {
  readonly id: number;
  readonly name: string;
  readonly options: readonly ComboOption[];
}

/** Respuesta de GET/PUT /api/v1/products/{id}/combo. */
export interface Combo {
  readonly components: readonly ComboComponent[];
  readonly groups: readonly ComboGroup[];
}

export interface ComboComponentRequest {
  readonly productId: number;
  readonly quantity: number;
}

export interface ComboOptionRequest {
  readonly productId: number;
  readonly active?: boolean;
}

export interface ComboGroupRequest {
  readonly name: string;
  readonly options: readonly ComboOptionRequest[];
}

/** Cuerpo de PUT /api/v1/products/{id}/combo: reemplaza toda la composición; listas vacías la quitan. */
export interface ComboRequest {
  readonly components: readonly ComboComponentRequest[];
  readonly groups: readonly ComboGroupRequest[];
}
