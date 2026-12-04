import { HttpClient, HttpParams } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Page } from '../../shared/http/page';
import {
  AdjustmentRequest,
  CategoryOption,
  InventorySummary,
  Lot,
  LotInRequest,
  Movement,
  MovementFilters,
  MovementQuery,
  MovementSummary,
  OutputRequest,
  OutputType,
  OutputResult,
  StockProductOption,
  WriteOffResult,
} from './inventory.model';

export const LOTS_URL = '/api/v1/inventory/lots';
export const OUTPUTS_URL = '/api/v1/inventory/outputs';
export const ADJUSTMENTS_URL = '/api/v1/inventory/adjustments';
export const OUTPUT_TYPES_URL = '/api/v1/inventory/output-types';
export const WRITE_OFF_URL = '/api/v1/inventory/expired/write-off';
/** PUT, PATCH …/active y DELETE de un tipo de salida. */
export function outputTypeUrl(id: number): string {
  return `${OUTPUT_TYPES_URL}/${id}`;
}
export const PRODUCTS_URL = '/api/v1/products';
export const INVENTORY_URL = '/api/v1/inventory';
export const SUMMARY_URL = '/api/v1/inventory/summary';
export const MOVEMENTS_URL = '/api/v1/inventory/movements';
export const MOVEMENTS_SUMMARY_URL = '/api/v1/inventory/movements/summary';
export const CATEGORIES_URL = '/api/v1/categories';

/** Filtros comunes del listado y del resumen de movimientos. */
function movementFilterParams(filters: MovementFilters): HttpParams {
  let params = new HttpParams();
  if (filters.q.trim()) params = params.set('q', filters.q.trim());
  if (filters.type) params = params.set('type', filters.type);
  if (filters.outputTypeId) params = params.set('outputTypeId', filters.outputTypeId);
  if (filters.from) params = params.set('from', filters.from);
  if (filters.to) params = params.set('to', filters.to);
  return params;
}
/** Movimientos recientes que muestra el detalle de un producto (CA4). */
export const RECENT_MOVEMENTS_SIZE = 10;

/** GET /api/v1/products/{id}/lots. */
export function productLotsUrl(productId: number): string {
  return `${PRODUCTS_URL}/${productId}/lots`;
}
/** Tamaño de página para el selector de productos de la entrada y la salida. */
export const PRODUCT_OPTIONS_SIZE = 100;

/** Acceso a la API de inventario (LCV-HU-04, LCV-HU-05, LCV-HU-06). */
@Service()
export class InventoryService {
  readonly #http = inject(HttpClient);

  /** Productos activos que controlan existencias, para el selector, ordenados por nombre, con su existencia vigente. */
  async productOptions(): Promise<readonly StockProductOption[]> {
    const params = new HttpParams()
      .set('size', PRODUCT_OPTIONS_SIZE)
      .set('sort', 'name,asc')
      // Los combos se venden sin lotes: no se les registran entradas, salidas ni ajustes.
      .set('tracksStock', true);
    const page = await firstValueFrom(this.#http.get<Page<StockProductOption>>(PRODUCTS_URL, { params }));
    return page.content.filter((product) => product.active);
  }

  /** HU-06 CA1: contadores y temporadas del filtro. */
  summary(): Promise<InventorySummary> {
    return firstValueFrom(this.#http.get<InventorySummary>(SUMMARY_URL));
  }

  /** HU-06 CA3: categorías del filtro. */
  categories(): Promise<readonly CategoryOption[]> {
    return firstValueFrom(this.#http.get<CategoryOption[]>(CATEGORIES_URL));
  }

  /** HU-06 CA4: lotes del producto. */
  productLots(productId: number): Promise<readonly Lot[]> {
    return firstValueFrom(this.#http.get<Lot[]>(productLotsUrl(productId)));
  }

  /** HU-06 CA4: movimientos recientes del producto (más reciente primero). */
  async recentMovements(productId: number): Promise<readonly Movement[]> {
    const params = new HttpParams().set('productId', productId).set('page', 0).set('size', RECENT_MOVEMENTS_SIZE);
    const page = await firstValueFrom(this.#http.get<Page<Movement>>(MOVEMENTS_URL, { params }));
    return page.content;
  }

  /** Full read-only ledger; filters and pagination are applied by the backend. */
  listMovements(query: MovementQuery): Promise<Page<Movement>> {
    const params = movementFilterParams(query)
      .set('page', query.page)
      .set('size', query.size)
      .set('sort', 'createdAt,desc');
    return firstValueFrom(this.#http.get<Page<Movement>>(MOVEMENTS_URL, { params }));
  }

  /** Tarjetas del historial: mismos filtros que el listado, calculados por el backend sobre todo el resultado. */
  movementSummary(filters: MovementFilters): Promise<MovementSummary> {
    return firstValueFrom(
      this.#http.get<MovementSummary>(MOVEMENTS_SUMMARY_URL, { params: movementFilterParams(filters) }),
    );
  }

  /** HU-04 CA1: registra el lote; el backend crea el movimiento `LOT_IN`. */
  registerLot(body: LotInRequest): Promise<Lot> {
    return firstValueFrom(this.#http.post<Lot>(LOTS_URL, body));
  }

  /** D73: the backend computes the signed difference and applies FEFO or creates an expiring lot. */
  adjust(body: AdjustmentRequest): Promise<void> {
    return firstValueFrom(this.#http.post<void>(ADJUSTMENTS_URL, body));
  }

  /** HU-05 CA1/CA2: salida manual; el backend consume FEFO y devuelve el reparto por lote. */
  registerOutput(body: OutputRequest): Promise<OutputResult> {
    return firstValueFrom(this.#http.post<OutputResult>(OUTPUTS_URL, body));
  }

  /** HU-05 CA3: deja en 0 los lotes vencidos (un movimiento por lote). */
  writeOffExpired(): Promise<WriteOffResult> {
    return firstValueFrom(this.#http.post<WriteOffResult>(WRITE_OFF_URL, null));
  }

  /** HU-25 CA1/CA2: tipos de salida por nombre; `activeOnly` deja solo los que ofrece "Registrar salida". */
  outputTypes(activeOnly = false): Promise<readonly OutputType[]> {
    const params = activeOnly ? new HttpParams().set('active', true) : new HttpParams();
    return firstValueFrom(this.#http.get<OutputType[]>(OUTPUT_TYPES_URL, { params }));
  }

  createOutputType(name: string): Promise<OutputType> {
    return firstValueFrom(this.#http.post<OutputType>(OUTPUT_TYPES_URL, { name }));
  }

  renameOutputType(id: number, name: string): Promise<OutputType> {
    return firstValueFrom(this.#http.put<OutputType>(outputTypeUrl(id), { name }));
  }

  setOutputTypeActive(id: number, active: boolean): Promise<OutputType> {
    return firstValueFrom(this.#http.patch<OutputType>(`${outputTypeUrl(id)}/active`, { active }));
  }

  /** Con movimientos el backend responde 409: solo se desactiva. */
  async deleteOutputType(id: number): Promise<void> {
    await firstValueFrom(this.#http.delete<void>(outputTypeUrl(id)));
  }
}
