import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ToastService } from '../../core/notifications/toast.service';
import { businessToday } from '../../shared/dates/business-date';
import { MENU_PAGE_SIZE } from '../menu/menu-page';
import { Product } from '../menu/product.model';
import { EXPORT_URL } from '../reports/reports.service';
import { InventoryPage, NO_EXPIRED_LOTS, WRITE_OFF_CONFIRM } from './inventory-page';
import {
  InventorySummary,
  Lot,
  Movement,
  MovementSummary,
  MovementTone,
  MovementType,
  movementLabel,
  movementTone,
  OutputResult,
  OutputType,
  quantityTone,
} from './inventory.model';
import {
  CATEGORIES_URL,
  INVENTORY_URL,
  LOTS_URL,
  MOVEMENTS_SUMMARY_URL,
  MOVEMENTS_URL,
  OUTPUT_TYPES_URL,
  OUTPUTS_URL,
  PRODUCTS_URL,
  productLotsUrl,
  SUMMARY_URL,
  WRITE_OFF_URL,
} from './inventory.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const CREATED: Lot = {
  id: 41,
  productId: 9,
  productName: 'Vino caliente',
  quantityReceived: 12,
  quantityAvailable: 12,
  expiresOn: businessToday(),
  seasonName: 'Navidad',
  receivedAt: '2026-11-27T15:00:00Z',
  status: 'EXPIRING',
};

function product(overrides: Partial<Product>): Product {
  return {
    id: 1,
    name: 'Copa de Malbec',
    categoryId: 2,
    categoryName: 'Vinos',
    price: 18000,
    controlUnit: 'Copa',
    purchasePresentation: 'Botella 750 ml',
    purchaseCost: 9000,
    supplier: 'Vinos del Valle',
    description: null,
    icon: '🍷',
    minStock: 4,
    active: true,
    seasonName: null,
    seasonUntil: null,
    available: 12,
    state: 'ON_MENU',
    orderable: true,
    blockReason: null,
    ...overrides,
  };
}

const PRODUCTS: Product[] = [
  product({ id: 1, name: 'Copa de Malbec' }),
  product({ id: 2, name: 'Tabla de quesos', categoryId: 7, categoryName: 'Tablas', available: 3, controlUnit: 'Tabla', purchaseCost: null, supplier: null }),
  product({ id: 3, name: 'Sangría', available: 12 }),
  product({ id: 4, name: 'Vino caliente', available: 0, state: 'OUT_OF_STOCK', orderable: false, blockReason: 'Agotado' }),
];

const SUMMARY: InventorySummary = {
  outOfStock: 1,
  lowStock: 1,
  expiring: 3,
  expiredUnits: 4,
  seasons: ['Navidad'],
};

const CATEGORIES = [
  { id: 2, name: 'Vinos', description: 'Copas y botellas', active: true },
  { id: 7, name: 'Tablas', description: null, active: false },
];

function pageOf<T>(content: readonly T[], totalElements = content.length) {
  return { content, page: 0, size: MENU_PAGE_SIZE, totalElements, totalPages: Math.max(1, Math.ceil(totalElements / MENU_PAGE_SIZE)) };
}

describe('InventoryPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<InventoryPage>;
  let root: HTMLElement;

  /** Atiende lo que pide la vista de productos: lista, conteos de las tarjetas, categorías y resumen. */
  async function flushCatalog(
    products: readonly Product[] = PRODUCTS,
    summary: InventorySummary = SUMMARY,
    total = products.length,
  ): Promise<void> {
    for (const request of http.match((r) => r.url === PRODUCTS_URL && r.params.get('size') !== '100')) {
      expect(request.request.params.has('sellable')).toBe(false); // D80: Inventario ve todos los productos
      const size = request.request.params.get('size');
      if (size === String(MENU_PAGE_SIZE) || size === '100') {
        request.flush(pageOf(products, total));
      } else if (request.request.params.get('state') === 'INACTIVE') {
        request.flush(pageOf([], 0));
      } else {
        request.flush(pageOf([], total));
      }
    }
    http.match((r) => r.url === CATEGORIES_URL).forEach((r) => r.flush(CATEGORIES));
    http.match((r) => r.url === SUMMARY_URL).forEach((r) => r.flush(summary));
    await settle();
    await fixture.whenStable();
  }

  /** Selector de productos de los formularios (size = 100). */
  const optionsRequest = () => http.expectOne((r) => r.url === PRODUCTS_URL && r.params.get('size') === '100');

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [InventoryPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(InventoryPage);
    root = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await flushCatalog();
  });

  afterEach(() => http.verify());

  const texts = (testId: string) =>
    Array.from(root.querySelectorAll<HTMLElement>(`[data-testid="${testId}"]`)).map((e) => e.textContent?.trim());
  const toastsOf = () => TestBed.inject(ToastService).toasts().map((t) => [t.kind, t.message]);
  const button = (testId: string) => root.querySelector<HTMLButtonElement>(`[data-testid="${testId}"]`)!;

  const OUTPUT_TYPES: OutputType[] = [
    { id: 5, name: 'Consumo interno', active: true },
    { id: 6, name: 'Merma', active: false },
  ];
  const NO_SUMMARY: MovementSummary = { entries: 0, exits: 0, adjustments: 0, total: 0 };
  const emptyHistory = { content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 };

  /** Atiende lo que el historial pide además del listado: tipos de salida y tarjetas de resumen. */
  function flushHistoryAux(summary: MovementSummary = NO_SUMMARY, types: readonly OutputType[] = OUTPUT_TYPES): void {
    http.match((r) => r.url === OUTPUT_TYPES_URL).forEach((r) => r.flush(types));
    http.match((r) => r.url === MOVEMENTS_SUMMARY_URL).forEach((r) => r.flush(summary));
  }

  /** Abre Movimientos y responde listado, tipos y resumen; devuelve las peticiones iniciales ya atendidas. */
  async function openHistory(
    rows: readonly Movement[] = [],
    summary: MovementSummary = NO_SUMMARY,
    types: readonly OutputType[] = OUTPUT_TYPES,
  ): Promise<void> {
    button('inventory-tab-history').click();
    await settle();
    http
      .expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'))
      .flush({ ...emptyHistory, content: rows, totalElements: rows.length });
    flushHistoryAux(summary, types);
    await settle();
    await fixture.whenStable();
  }

  const productRows = () => Array.from(root.querySelectorAll<HTMLElement>('[data-testid="inventory-product-row"]'));

  /** Abre un formulario de movimiento por el selector de la fila «Movimiento» (las acciones sueltas pasaron al selector). */
  async function openMovementForm(kind: 'entry' | 'output' | 'adjustment'): Promise<void> {
    productRows()[0].querySelector<HTMLButtonElement>('[data-testid="movement-product"]')!.click();
    await fixture.whenStable();
    button(`movement-choice-${kind}`).click();
    await fixture.whenStable();
  }

  // ------------------------------------------------------------------ S11 · vista principal del demo

  it('S11 opens on Productos with the demo header and without the old lot dashboard texts', () => {
    expect(root.querySelector('h2')?.textContent?.trim()).toBe('Inventario');
    expect(root.querySelector('[role="dialog"]')).toBeNull();
    expect(root.textContent).not.toContain('Existencias por producto, lotes, temporadas y fechas de vencimiento');
    expect(root.textContent).not.toContain('Por vencer (≤ 3 días)');
    expect(root.textContent).not.toContain('Unidades vencidas');
    expect(root.querySelector('#inv-season')).toBeNull();
    expect(root.textContent).not.toContain('Todas las temporadas');
    expect(root.querySelector('[data-testid="inventory-table"]')).toBeNull();
  });

  it('S11 shows the Productos, Categorías and Movimientos tabs with Productos selected', () => {
    expect(button('inventory-tab-products').textContent?.trim()).toBe('Productos');
    expect(button('inventory-tab-categories').textContent?.trim()).toBe('Categorías');
    expect(button('inventory-tab-history').textContent?.trim()).toBe('Movimientos');
    expect(button('inventory-tab-products').getAttribute('aria-selected')).toBe('true');
    expect(button('inventory-tab-categories').getAttribute('aria-selected')).toBe('false');
    expect(root.querySelector('[data-testid="product-inventory-table"]')).not.toBeNull();
  });

  it('S11 paints the four product cards: registered, available, low stock and out of stock', () => {
    expect(root.querySelector('[data-testid="inventory-product-stats"]')?.textContent).toContain('Productos registrados');
    expect(root.querySelector('[data-testid="inventory-product-stats"]')?.textContent).toContain('Existencias disponibles');
    expect(root.querySelector('[data-testid="inventory-product-stats"]')?.textContent).toContain('Stock bajo');
    expect(root.querySelector('[data-testid="inventory-product-stats"]')?.textContent).toContain('Agotados');
    expect(texts('inventory-registered-count')).toEqual(['4']);
    expect(texts('inventory-available-count')).toEqual(['2']);
    expect(texts('inventory-low-count')).toEqual(['1']);
    expect(texts('inventory-out-count')).toEqual(['1']);
  });

  it('S11 shows the product columns of the demo', () => {
    const headers = Array.from(root.querySelectorAll('[data-testid="product-inventory-table"] th')).map((h) => h.textContent?.trim());
    expect(headers).toEqual([
      'Producto',
      'Categoría',
      'Unidad',
      'Existencia',
      'Stock mínimo',
      'Costo de compra',
      'Lugar de compra',
      'Estado',
      'Acciones',
    ]);
  });

  it('S11 each row shows category, unit, stock, minimum, purchase cost, supplier and state', () => {
    expect(productRows().map((r) => r.querySelector('strong')?.textContent?.trim())).toEqual([
      'Copa de Malbec',
      'Tabla de quesos',
      'Sangría',
      'Vino caliente',
    ]);
    const first = productRows()[0];
    expect(first.querySelector('[data-label="Categoría"]')?.textContent?.trim()).toBe('Vinos');
    expect(first.querySelector('[data-label="Unidad"]')?.textContent?.trim()).toBe('Copa');
    // T5-vis: la existencia es el número en negrita y la unidad en gris debajo.
    expect(first.querySelector('[data-label="Existencia"] strong')?.textContent?.trim()).toBe('12');
    expect(first.querySelector('[data-label="Existencia"] small')?.textContent?.trim()).toBe('copa(s)');
    expect(first.querySelector('[data-label="Stock mínimo"]')?.textContent).toContain('4');
    expect(first.querySelector('[data-label="Stock mínimo"] small')?.textContent?.trim()).toBe('copa(s)');
    expect(first.querySelector('[data-label="Costo de compra"]')?.textContent).toContain('9.000');
    expect(first.querySelector('[data-label="Lugar de compra"]')?.textContent?.trim()).toBe('Vinos del Valle');
    expect(productRows()[1].querySelector('[data-label="Costo de compra"]')?.textContent?.trim()).toBe('—');
    expect(productRows()[1].querySelector('[data-label="Lugar de compra"]')?.textContent?.trim()).toBe('—');
    expect(productRows().map((r) => r.querySelector('[data-label="Estado"]')?.textContent?.trim())).toEqual([
      'Disponible',
      'Stock bajo',
      'Disponible',
      'Agotado',
    ]);
  });

  it('S11 each row offers Movimiento and Editar', () => {
    for (const row of productRows()) {
      expect(row.querySelector('[data-testid="movement-product"]')?.textContent?.trim()).toBe('Movimiento');
      expect(row.querySelector('[data-testid="edit-product"]')?.textContent?.trim()).toBe('Editar');
    }
  });

  it('S11 search, category and state filters exist and there is no season filter', async () => {
    expect(root.querySelector('#menu-search')).not.toBeNull();
    const category = root.querySelector<HTMLSelectElement>('#menu-category')!;
    category.value = '7';
    category.dispatchEvent(new Event('change'));
    const request = http.expectOne((r) => r.url === PRODUCTS_URL && r.params.get('categoryId') === '7' && r.params.get('size') === String(MENU_PAGE_SIZE));
    request.flush(pageOf([PRODUCTS[1]]));
    await settle();
    await fixture.whenStable();
    expect(productRows().length).toBe(1);
    expect(Array.from(root.querySelector<HTMLSelectElement>('#inventory-stock-state')!.options).map((o) => o.textContent?.trim())).toEqual([
      'Todos los estados',
      'Disponible',
      'Stock bajo',
      'Agotado',
    ]);
    expect(root.querySelector('#inv-season')).toBeNull();
  });

  it('D80 Inventory does not filter by sellable and marks non-sellable products with an "Insumo" pill', async () => {
    const category = root.querySelector<HTMLSelectElement>('#menu-category')!;
    category.value = '2';
    category.dispatchEvent(new Event('change'));
    const request = http.expectOne((r) => r.url === PRODUCTS_URL && r.params.get('categoryId') === '2' && r.params.get('size') === String(MENU_PAGE_SIZE));
    expect(request.request.params.has('sellable')).toBe(false);
    request.flush(pageOf([PRODUCTS[0], { ...PRODUCTS[2], name: 'Uva isabelina', sellable: false }]));
    await settle();
    await fixture.whenStable();
    expect(productRows().length).toBe(2);
    expect(texts('supply-pill')).toEqual(['Insumo']);
  });

  it('D82 the product list of Inventory only asks for products that control stock', async () => {
    const select = root.querySelector<HTMLSelectElement>('#inventory-stock-state')!;
    select.value = 'OUT';
    select.dispatchEvent(new Event('change'));
    const request = http.expectOne((r) => r.url === PRODUCTS_URL && r.params.get('size') === '100');
    expect(request.request.params.get('tracksStock')).toBe('true');
    request.flush(pageOf(PRODUCTS));
    await settle();
  });

  it('S11 filtering by stock state shows every matching product, not only the first page', async () => {
    const select = root.querySelector<HTMLSelectElement>('#inventory-stock-state')!;
    select.value = 'OUT';
    select.dispatchEvent(new Event('change'));
    const request = http.expectOne((r) => r.url === PRODUCTS_URL && r.params.get('size') === '100');
    request.flush(pageOf(PRODUCTS));
    await settle();
    await fixture.whenStable();
    expect(productRows().map((r) => r.querySelector('strong')?.textContent?.trim())).toEqual(['Vino caliente']);
  });

  /** Abre la pestaña Categorías y atiende la lista y los conteos de productos por categoría. */
  async function openCategoriesTab(countOfCategory2 = 0): Promise<void> {
    button('inventory-tab-categories').click();
    await fixture.whenStable();
    http.expectOne(CATEGORIES_URL).flush(CATEGORIES);
    await settle();
    await fixture.whenStable();
    for (const request of http.match((r) => r.url === PRODUCTS_URL)) {
      request.flush(pageOf([], request.request.params.get('categoryId') === '2' ? countOfCategory2 : 0));
    }
    await settle();
    await fixture.whenStable();
  }

  it('S11 switches to the category view with active state, products and category actions', async () => {
    await openCategoriesTab(3);

    expect(button('inventory-tab-categories').getAttribute('aria-selected')).toBe('true');
    expect(root.querySelector('[data-testid="product-inventory-table"]')).toBeNull();
    expect(texts('category-name')).toEqual(['Vinos', 'Tablas']);
    expect(texts('category-active')).toEqual(['Activa', 'Inactiva']);
    expect(texts('category-count')[0]).toContain('3 productos asociados');
    expect(texts('toggle-category-active')).toEqual(['Desactivar', 'Activar']);
    expect(root.querySelectorAll('[data-testid="edit-category"]').length).toBe(2);
    expect(root.querySelectorAll('[data-testid="delete-category"]').length).toBe(2);
    expect(root.querySelector('[data-testid="add-category"]')).not.toBeNull();
    expect(root.querySelector('[role="dialog"]')).toBeNull();
  });

  it('S11 deactivating a category sends the existing contract and reloads the list', async () => {
    await openCategoriesTab();

    root.querySelector<HTMLButtonElement>('[data-testid="toggle-category-active"]')!.click();
    await settle();
    const put = http.expectOne(`${CATEGORIES_URL}/2`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ name: 'Vinos', description: 'Copas y botellas', active: false });
    put.flush({ ...CATEGORIES[0], active: false });
    await settle();
    http.expectOne(CATEGORIES_URL).flush([{ ...CATEGORIES[0], active: false }, CATEGORIES[1]]);
    await settle();
    await fixture.whenStable();
    http.match((r) => r.url === PRODUCTS_URL).forEach((r) => r.flush(pageOf([], 0)));
    await settle();
    await fixture.whenStable();
    expect(texts('category-active')).toEqual(['Inactiva', 'Inactiva']);
  });

  it('S11 switches to the paginated movement history from the Movimientos tab', async () => {
    button('inventory-tab-history').click();
    await settle();
    const initial = http.expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'));
    expect(initial.request.params.get('page')).toBe('0');
    expect(initial.request.params.get('sort')).toBe('createdAt,desc');
    initial.flush({
      content: [{
        id: 99,
        createdAt: '2026-11-27T15:30:00Z',
        productId: 3,
        productName: 'Vino caliente',
        lotId: null,
        type: 'ADJUSTMENT',
        quantity: 2,
        note: 'Conteo físico',
        orderId: null,
        userName: 'Admin',
        previousStock: 4,
        newStock: 6,
        origin: 'ADJUSTMENT',
      }],
      page: 0,
      size: 10,
      totalElements: 11,
      totalPages: 2,
    });
    flushHistoryAux();
    await settle();
    await fixture.whenStable();
    expect(button('inventory-tab-history').getAttribute('aria-selected')).toBe('true');
    expect(root.querySelector('[data-testid="movement-history-title"]')?.textContent).toContain('Historial de movimientos');
    expect(root.querySelector('[data-testid="movement-row"] [data-label="Origen"]')?.textContent?.trim()).toBe('Ajuste');
    expect(root.querySelector('[data-testid="movement-row"] [data-label="Usuario"]')?.textContent?.trim()).toBe('Admin');
    expect(root.querySelector('[data-testid="movement-edit"]')).toBeNull();
    expect(root.querySelector('[data-testid="movement-delete"]')).toBeNull();
    expect(root.querySelector('[data-testid="product-inventory-table"]')).toBeNull();

    root.querySelector<HTMLButtonElement>('[data-testid="pagination-next"]')!.click();
    const nextPage = http.expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'));
    expect(nextPage.request.params.get('page')).toBe('1');
    nextPage.flush({ content: [], page: 1, size: 10, totalElements: 11, totalPages: 2 });
    await settle();

    const search = root.querySelector<HTMLInputElement>('#movement-search')!;
    search.value = 'Vino';
    search.dispatchEvent(new Event('input'));
    const textFilter = http.expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'));
    expect(textFilter.request.params.get('q')).toBe('Vino');
    expect(textFilter.request.params.get('page')).toBe('0');
    textFilter.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    flushHistoryAux();
    await settle();

    const type = root.querySelector<HTMLSelectElement>('#movement-type')!;
    type.value = 'ADJUSTMENT';
    type.dispatchEvent(new Event('change'));
    const typeFilter = http.expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'));
    expect(typeFilter.request.params.get('type')).toBe('ADJUSTMENT');
    typeFilter.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    flushHistoryAux();
    await settle();
  });

  it('S11 going back from the history returns to Productos through the tab', async () => {
    button('inventory-tab-history').click();
    await settle();
    http.expectOne((r) => r.url === MOVEMENTS_URL).flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    flushHistoryAux();
    await settle();
    await fixture.whenStable();
    button('inventory-tab-products').click();
    await fixture.whenStable();
    await flushCatalog();
    expect(button('inventory-tab-products').getAttribute('aria-selected')).toBe('true');
    expect(root.querySelector('[data-testid="product-inventory-table"]')).not.toBeNull();
  });

  // ------------------------------------------------------------------ T5 · historial (hallazgos de la validación)

  const mv = (overrides: Partial<Movement>): Movement => ({
    id: 1,
    createdAt: '2026-11-27T15:30:00Z',
    productId: 3,
    productName: 'Sangría',
    lotId: null,
    type: 'LOT_IN',
    quantity: 1,
    note: null,
    orderId: null,
    userName: 'Admin',
    previousStock: 0,
    newStock: 1,
    origin: 'INVENTORY',
    ...overrides,
  });
  const summaryRequests = () => http.match((r) => r.url === MOVEMENTS_SUMMARY_URL);
  const historyRows = () => Array.from(root.querySelectorAll<HTMLElement>('[data-testid="movement-row"]'));
  const cell = (row: HTMLElement, label: string) => row.querySelector(`[data-label="${label}"]`)!.textContent!.trim();

  it('T5 CA1 the four history cards come from /movements/summary and follow the active filters', async () => {
    await openHistory([], { entries: 3, exits: 2, adjustments: 1, total: 6 });
    expect(texts('movement-summary-entries')).toEqual(['3']);
    expect(texts('movement-summary-exits')).toEqual(['2']);
    expect(texts('movement-summary-adjustments')).toEqual(['1']);
    expect(texts('movement-summary-total')).toEqual(['6']);
    const cards = root.querySelector('[data-testid="movement-summary"]')!.textContent!;
    for (const title of ['Entradas registradas', 'Salidas registradas', 'Ajustes registrados', 'Total de movimientos']) {
      expect(cards).toContain(title);
    }

    const search = root.querySelector<HTMLInputElement>('#movement-search')!;
    search.value = 'Vino';
    search.dispatchEvent(new Event('input'));
    const type = root.querySelector<HTMLSelectElement>('#movement-type')!;
    type.value = 'OUTPUT_TYPE:5';
    type.dispatchEvent(new Event('change'));
    const from = root.querySelector<HTMLInputElement>('#movement-from')!;
    from.value = '2026-11-01';
    from.dispatchEvent(new Event('change'));
    http.match((r) => r.url === MOVEMENTS_URL).forEach((r) => r.flush(emptyHistory));
    const requests = summaryRequests();
    const last = requests[requests.length - 1];
    expect(last.request.params.get('q')).toBe('Vino');
    expect(last.request.params.get('type')).toBe('MANUAL_OUT');
    expect(last.request.params.get('outputTypeId')).toBe('5');
    expect(last.request.params.get('from')).toBe('2026-11-01');
    expect(last.request.params.has('page')).toBe(false);
    requests.forEach((r) => r.flush({ entries: 0, exits: 4, adjustments: 0, total: 4 }));
    await settle();
    await fixture.whenStable();
    expect(texts('movement-summary-total')).toEqual(['4']);
  });

  describe('T5-fix date range', () => {
    const setDate = (id: string, value: string) => {
      const input = root.querySelector<HTMLInputElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('change'));
    };
    const flushAll = async (summary: MovementSummary = NO_SUMMARY) => {
      http.match((r) => r.url === MOVEMENTS_URL).forEach((r) => r.flush(emptyHistory));
      summaryRequests().forEach((r) => r.flush(summary));
      await settle();
      await fixture.whenStable();
    };
    const errorBox = () => root.querySelector<HTMLElement>('[data-testid="movement-range-error"]');

    it('T5-fix from after to: no requests, inline alert, both fields invalid, cards keep the last value; fixing reloads', async () => {
      await openHistory([], { entries: 3, exits: 2, adjustments: 1, total: 6 });
      setDate('movement-to', '2026-11-10');
      await flushAll({ entries: 3, exits: 2, adjustments: 1, total: 6 });
      expect(errorBox()).toBeNull();

      setDate('movement-from', '2026-11-20');
      fixture.detectChanges();
      expect(http.match((r) => r.url === MOVEMENTS_URL || r.url === MOVEMENTS_SUMMARY_URL)).toHaveLength(0);
      expect(errorBox()?.textContent?.trim()).toBe('La fecha inicial no puede ser posterior a la fecha final.');
      expect(errorBox()?.getAttribute('role')).toBe('alert');
      for (const id of ['movement-from', 'movement-to']) {
        const input = root.querySelector<HTMLInputElement>(`#${id}`)!;
        expect(input.getAttribute('aria-invalid')).toBe('true');
        expect(input.getAttribute('aria-describedby')).toBe('movement-range-error');
      }
      expect(texts('movement-summary-total')).toEqual(['6']);
      expect(toastsOf()).toEqual([]);

      setDate('movement-from', '2026-11-05');
      fixture.detectChanges();
      await flushAll({ entries: 1, exits: 0, adjustments: 0, total: 1 });
      expect(errorBox()).toBeNull();
      expect(root.querySelector('#movement-from')!.getAttribute('aria-invalid')).toBeNull();
      expect(texts('movement-summary-total')).toEqual(['1']);
    });

    it('T5-fix equal dates are a valid range and still load', async () => {
      await openHistory();
      setDate('movement-from', '2026-11-10');
      await flushAll();
      setDate('movement-to', '2026-11-10');
      fixture.detectChanges();
      expect(errorBox()).toBeNull();
      const requests = summaryRequests();
      expect(requests).toHaveLength(1);
      expect(requests[0].request.params.get('from')).toBe('2026-11-10');
      expect(requests[0].request.params.get('to')).toBe('2026-11-10');
      requests[0].flush(NO_SUMMARY);
      http.match((r) => r.url === MOVEMENTS_URL).forEach((r) => r.flush(emptyHistory));
      await settle();
    });
  });

  it('T5 CA1 the cards and the list reload after registering a movement', async () => {
    await openHistory([], { entries: 1, exits: 0, adjustments: 0, total: 1 });
    fixture.componentInstance.reload();
    await flushCatalog();
    await settle();
    http.match((r) => r.url === MOVEMENTS_URL).forEach((r) => r.flush(emptyHistory));
    const requests = summaryRequests();
    expect(requests.length).toBe(1);
    requests[0].flush({ entries: 2, exits: 0, adjustments: 0, total: 2 });
    flushHistoryAux();
    await settle();
    await fixture.whenStable();
    expect(texts('movement-summary-entries')).toEqual(['2']);
  });

  it('T5 CA2 the type filter lists the homologated options and sends type and outputTypeId', async () => {
    await openHistory();
    const select = root.querySelector<HTMLSelectElement>('#movement-type')!;
    const labels = Array.from(select.options).map((o) => o.textContent!.trim());
    expect(labels).toEqual([
      'Todos los tipos',
      'Entrada',
      'Ajuste',
      'Salida manual (todas)',
      'Consumo interno',
      'Merma (inactivo)',
      'Venta directa',
      'Devolución por cancelación',
      'Baja por vencimiento',
    ]);
    expect(labels).not.toContain('Ajuste anterior');
    expect(Array.from(select.options).map((o) => o.value)).not.toContain('ADJUSTMENT_OUT');

    const pick = async (value: string) => {
      select.value = value;
      select.dispatchEvent(new Event('change'));
      const list = http.expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'));
      flushHistoryAux();
      list.flush(emptyHistory);
      await settle();
      return list.request.params;
    };
    const output = await pick('OUTPUT_TYPE:5');
    expect([output.get('type'), output.get('outputTypeId')]).toEqual(['MANUAL_OUT', '5']);
    const manual = await pick('MANUAL_OUT');
    expect([manual.get('type'), manual.has('outputTypeId')]).toEqual(['MANUAL_OUT', false]);
    const adjustment = await pick('ADJUSTMENT');
    expect([adjustment.get('type'), adjustment.has('outputTypeId')]).toEqual(['ADJUSTMENT', false]);
    const all = await pick('');
    expect([all.has('type'), all.has('outputTypeId')]).toEqual([false, false]);
  });

  it('T5-fix the type filter has a single Ajuste option and hides the legacy Ajuste output type', async () => {
    await openHistory([], NO_SUMMARY, [
      { id: 4, name: 'Ajuste', active: true },
      { id: 5, name: 'Consumo interno', active: true },
      { id: 7, name: ' ajuste ', active: false },
    ]);
    const select = root.querySelector<HTMLSelectElement>('#movement-type')!;
    const options = Array.from(select.options);
    const labels = options.map((o) => o.textContent!.trim());
    expect(labels).toEqual([
      'Todos los tipos',
      'Entrada',
      'Ajuste',
      'Salida manual (todas)',
      'Consumo interno',
      'Venta directa',
      'Devolución por cancelación',
      'Baja por vencimiento',
    ]);
    expect(labels.filter((l) => l === 'Ajuste').length).toBe(1);
    expect(options.map((o) => o.value)).not.toContain('OUTPUT_TYPE:4');

    select.value = 'ADJUSTMENT';
    select.dispatchEvent(new Event('change'));
    const list = http.expectOne((r) => r.url === MOVEMENTS_URL && !r.params.has('productId'));
    flushHistoryAux();
    list.flush(emptyHistory);
    await settle();
    expect([list.request.params.get('type'), list.request.params.has('outputTypeId')]).toEqual(['ADJUSTMENT', false]);
  });

  it('T5 CA2 legacy output types and adjustments show an understandable label in the row', async () => {
    await openHistory([
      mv({ id: 1, type: 'ADJUSTMENT_OUT', quantity: -2 }),
      mv({ id: 2, type: 'ADJUSTMENT', quantity: 2 }),
      mv({ id: 3, type: 'WASTE_OUT', quantity: -1 }),
      mv({ id: 4, type: 'MANUAL_OUT', outputTypeName: 'Cortesía', quantity: -1 }),
    ]);
    expect(historyRows().map((row) => cell(row, 'Tipo'))).toEqual(['Ajuste', 'Ajuste', 'Merma', 'Cortesía']);
  });

  it('T5-fix every backend movement type has a non-empty label and the expected pill and quantity tones', () => {
    const truth: Record<MovementType, [string, MovementTone, MovementTone, MovementTone]> = {
      // type: [label, pill tone, quantity tone when positive, quantity tone when negative]
      LOT_IN: ['Entrada', 'in', 'in', 'out'],
      ORDER_CANCEL_RETURN: ['Devolución por cancelación', 'in', 'in', 'out'],
      SALE: ['Venta', 'sale', 'in', 'out'],
      MANUAL_OUT: ['Salida', 'out', 'in', 'out'],
      WASTE_OUT: ['Merma', 'out', 'in', 'out'],
      DAMAGED_OUT: ['Producto dañado', 'out', 'in', 'out'],
      INTERNAL_USE_OUT: ['Consumo interno', 'out', 'in', 'out'],
      EXPIRED_WRITE_OFF: ['Baja por vencimiento', 'out', 'in', 'out'],
      ADJUSTMENT_OUT: ['Ajuste', 'adjust', 'adjust', 'adjust'],
      ADJUSTMENT_IN: ['Ajuste', 'adjust', 'adjust', 'adjust'],
      ADJUSTMENT: ['Ajuste', 'adjust', 'adjust', 'adjust'],
    };
    for (const [type, [label, pill, qtyPos, qtyNeg]] of Object.entries(truth) as [MovementType, [string, MovementTone, MovementTone, MovementTone]][]) {
      expect(movementLabel({ type, outputTypeName: null }), type).toBe(label);
      expect(movementTone(type), type).toBe(pill);
      expect(quantityTone({ type, quantity: 2 }), type).toBe(qtyPos);
      expect(quantityTone({ type, quantity: -2 }), type).toBe(qtyNeg);
    }
  });

  it('T5-fix an ADJUSTMENT_IN row and its detail show Ajuste, amber pill and +n in amber', async () => {
    await openHistory([mv({ id: 1, type: 'ADJUSTMENT_IN', quantity: 2 })]);
    const row = historyRows()[0];
    const pill = row.querySelector('[data-label="Tipo"] span')!;
    const qty = row.querySelector('[data-label="Cantidad"] span')!;
    expect(pill.textContent?.trim()).toBe('Ajuste');
    expect(pill.className).toBe('movement-type movement-adjust');
    expect(qty.textContent?.trim()).toBe('+2');
    expect(qty.className).toBe('quantity qty-adjust');

    row.click();
    await settle();
    const type = root.querySelector('[data-testid="detail-type"]')!;
    const quantity = root.querySelector('[data-testid="detail-quantity"]')!;
    expect(type.textContent?.trim()).toBe('Ajuste');
    expect(Array.from(type.classList).sort()).toEqual(['movement-adjust', 'movement-type']);
    expect(quantity.textContent?.trim()).toBe('+2');
    expect(Array.from(quantity.classList).sort()).toEqual(['qty-adjust', 'quantity']);
  });

  it('T5 CA3 the Origen column never shows technical codes and keeps the order reference', async () => {
    await openHistory([
      mv({ id: 1, origin: 'INITIAL_STOCK', note: null }),
      mv({ id: 2, origin: 'INVENTORY', note: 'Conteo' }),
      mv({ id: 3, origin: 'ORDERS', type: 'SALE', quantity: -1, orderId: 7, note: null }),
      mv({ id: 4, origin: 'ORDERS', type: 'SALE', quantity: -1, orderId: null, note: 'Venta' }),
      mv({ id: 5, origin: 'CODIGO_RARO', note: 'x' }),
      mv({ id: 6, origin: undefined, note: 'y' }),
    ]);
    const rows = historyRows();
    expect(rows.map((row) => cell(row, 'Origen'))).toEqual([
      'Existencia inicial',
      'Inventario manual',
      'Pedido #7',
      'Pedido / venta',
      'Otro',
      'Otro',
    ]);
    const visible = root.querySelector('[data-testid="movement-table"]')!.textContent!;
    for (const code of ['INITIAL_STOCK', 'INVENTORY', 'ORDERS', 'CODIGO_RARO']) expect(visible).not.toContain(code);
    expect(rows[4].querySelector('[data-label="Origen"]')!.getAttribute('title')).toBe('CODIGO_RARO');
    expect(cell(rows[0], 'Motivo / referencia')).toBe('Existencia inicial al crear el producto');
    expect(cell(rows[2], 'Motivo / referencia')).toBe('Pedido #7');
    expect(cell(rows[1], 'Motivo / referencia')).toBe('Conteo');
  });

  it('T5 CA4 the product list shows the purchase presentation under the name or "Sin presentación definida"', async () => {
    const presentations = Array.from(root.querySelectorAll<HTMLElement>('[data-testid="inventory-product-presentation"]'));
    expect(presentations.map((e) => e.textContent!.trim())).toEqual([
      'Botella 750 ml',
      'Botella 750 ml',
      'Botella 750 ml',
      'Botella 750 ml',
    ]);
    fixture.componentInstance.reload();
    await flushCatalog([product({ id: 9, name: 'Sin datos', purchasePresentation: null })]);
    expect(root.querySelector('[data-testid="inventory-product-presentation"]')!.textContent!.trim()).toBe(
      'Sin presentación definida',
    );
    expect(root.querySelector('[data-testid="inventory-product-row"]')!.textContent).toContain('Venta:');
  });

  it('S11 keeps the secondary actions: CSV, output types and write-off', () => {
    expect(button('export-movements-csv').textContent?.trim()).toBe('Exportar movimientos (CSV)');
    expect(button('open-output-types').textContent?.trim()).toBe('Tipos de salida');
    expect(button('write-off-expired').textContent?.trim()).toBe('Dar de baja vencidos');
  });

  it('S11 never reads or writes localStorage', async () => {
    const getItem = vi.spyOn(Storage.prototype, 'getItem');
    const setItem = vi.spyOn(Storage.prototype, 'setItem');
    await openCategoriesTab();
    expect(getItem).not.toHaveBeenCalled();
    expect(setItem).not.toHaveBeenCalled();
  });

  // ------------------------------------------------------------------ Movimiento por producto

  it('S11 "Movimiento" asks the kind and opens the FEFO entry form with the product preselected', async () => {
    productRows()[0].querySelector<HTMLButtonElement>('[data-testid="movement-product"]')!.click();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-chooser"]')?.textContent).toContain('Copa de Malbec');
    expect(texts('movement-choice-entry')).toEqual(['Registrar entrada']);
    expect(texts('movement-choice-output')).toEqual(['Registrar salida']);
    expect(texts('movement-choice-adjustment')).toEqual(['Ajustar existencia']);

    button('movement-choice-entry').click();
    await fixture.whenStable();
    optionsRequest().flush({
      content: [{ id: 1, name: 'Copa de Malbec', seasonName: null, available: 12, active: true }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    await settle();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-chooser"]')).toBeNull();
    expect(root.querySelector<HTMLSelectElement>('#li-product')!.value).toBe('1');
  });

  // ------------------------------------------------------------------ Ajustes (D73)

  async function openAdjustment(): Promise<void> {
    await openMovementForm('adjustment');
    optionsRequest().flush({
      content: [{ id: 9, name: 'Vino caliente', seasonName: null, available: 5, active: true }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    await settle();
    await fixture.whenStable();
  }

  it('records positive adjustments with an expiry only after reason and whole-unit count are valid', async () => {
    await openAdjustment();
    const product = root.querySelector<HTMLSelectElement>('#adj-product')!;
    product.value = '9';
    product.dispatchEvent(new Event('change'));
    for (const [id, value] of [['adj-counted-stock', '8.5'], ['adj-reason', 'Conteo físico']]) {
      const input = root.querySelector<HTMLInputElement | HTMLTextAreaElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    await fixture.whenStable();
    button('save-adjustment').click();
    await settle();
    expect(root.querySelector('[data-testid="error-countedStock"]')?.textContent?.trim()).toBe(
      'La existencia contada debe ser un número entero.',
    );
    expect(root.querySelector('[data-testid="error-expiresOn"]')?.textContent?.trim()).toBe(
      'Indica la fecha de vencimiento del sobrante.',
    );
    const count = root.querySelector<HTMLInputElement>('#adj-counted-stock')!;
    count.value = '8';
    count.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    button('save-adjustment').click();
    await settle();
    http.expectNone('/api/v1/inventory/adjustments');

    const expiry = root.querySelector<HTMLInputElement>('#adj-expires-on')!;
    expiry.value = businessToday(new Date(Date.now() - 86_400_000));
    expiry.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    button('save-adjustment').click();
    await settle();
    expect(root.querySelector('[data-testid="error-expiresOn"]')?.textContent?.trim()).toBe(
      'El vencimiento no puede ser anterior a hoy.',
    );
    http.expectNone('/api/v1/inventory/adjustments');

    expiry.value = '2099-12-31';
    expiry.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    button('save-adjustment').click();
    await settle();
    const request = http.expectOne('/api/v1/inventory/adjustments');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ productId: 9, countedStock: 8, reason: 'Conteo físico', expiresOn: '2099-12-31' });
    request.flush(null);
    await settle();
    await flushCatalog();
  });


  it('records a negative adjustment without an expiry date', async () => {
    await openAdjustment();
    const product = root.querySelector<HTMLSelectElement>('#adj-product')!;
    product.value = '9';
    product.dispatchEvent(new Event('change'));
    const count = root.querySelector<HTMLInputElement>('#adj-counted-stock')!;
    count.value = '3';
    count.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(root.querySelector('#adj-expires-on')).toBeNull();
    button('save-adjustment').click();
    await settle();
    expect(root.querySelector('[data-testid="error-reason"]')?.textContent?.trim()).toBe('Escribe el motivo del ajuste.');
    http.expectNone('/api/v1/inventory/adjustments');
    const reason = root.querySelector<HTMLTextAreaElement>('#adj-reason')!;
    reason.value = 'Conteo físico';
    reason.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    button('save-adjustment').click();
    await settle();
    const request = http.expectOne('/api/v1/inventory/adjustments');
    expect(request.request.body).toEqual({ productId: 9, countedStock: 3, reason: 'Conteo físico' });
    request.flush(null);
    await settle();
    await flushCatalog();
  });

  // ------------------------------------------------------------------ Detalle de lotes (secundario)

  const LOTS: Lot[] = [
    { ...CREATED, id: 8, productId: 3, productName: 'Sangría', quantityReceived: 10, quantityAvailable: 6, expiresOn: '2026-12-02', seasonName: null, status: 'ACTIVE' },
    { ...CREATED, id: 5, productId: 3, productName: 'Sangría', quantityReceived: 4, quantityAvailable: 4, expiresOn: '2026-11-20', seasonName: 'Halloween', status: 'EXPIRED' },
    { ...CREATED, id: 2, productId: 3, productName: 'Sangría', quantityReceived: 5, quantityAvailable: 0, expiresOn: '2026-11-10', seasonName: null, status: 'CONSUMED' },
  ];

  const move = (id: number, type: Movement['type'], quantity: number): Movement => ({
    id,
    createdAt: '2026-11-27T15:30:00Z',
    productId: 3,
    productName: 'Sangría',
    lotId: 8,
    type,
    quantity,
    note: type === 'WASTE_OUT' ? 'Se cayó una jarra' : null,
    orderId: null,
    userName: 'Admin',
  });

  const MOVES: Movement[] = [move(1, 'LOT_IN', 10), move(2, 'SALE', -2), move(4, 'WASTE_OUT', -1), move(8, 'EXPIRED_WRITE_OFF', -4)];

  async function openSangria(lots: readonly Lot[] = LOTS, moves: readonly Movement[] = MOVES): Promise<void> {
    productRows()[2].querySelector<HTMLButtonElement>('[data-testid="view-product-lots"]')!.click();
    await fixture.whenStable();
    http.expectOne(productLotsUrl(3)).flush(lots);
    const request = http.expectOne((r) => r.url === MOVEMENTS_URL);
    expect(request.request.params.get('productId')).toBe('3');
    request.flush({ content: moves, page: 0, size: 10, totalElements: moves.length, totalPages: 1 });
    await settle();
    await fixture.whenStable();
  }

  it('CA4 "Ver lotes" opens the lot detail with FEFO lots, status pills and recent movements', async () => {
    await openSangria();
    const detail = root.querySelector('[data-testid="lot-detail"]')!;
    expect(detail.querySelector('h3')?.textContent).toContain('Sangría');
    expect(texts('lot-expires')).toEqual(['10/11/2026', '20/11/2026', '02/12/2026']);
    expect(texts('lot-status')).toEqual(['Consumido', 'Vencido', 'Vigente']);
    expect(texts('movement-type')).toEqual(['Entrada', 'Venta', 'Merma', 'Baja por vencimiento']);
    expect(texts('movement-qty')).toEqual(['+10', '−2', '−1', '−4']);
  });

  it('HU-25 CA1 a MANUAL_OUT movement shows its outputTypeName; legacy types keep their historic label', async () => {
    await openSangria(LOTS, [
      { ...move(1, 'MANUAL_OUT', -2), outputTypeName: 'Cortesía' },
      move(2, 'WASTE_OUT', -1),
    ]);
    expect(texts('movement-type')).toEqual(['Cortesía', 'Merma']);
  });

  it('CA4 the detail lists recent movements with Spanish types, signed quantity, Bogotá time, note and user', async () => {
    await openSangria(LOTS, [
      move(1, 'LOT_IN', 10),
      move(2, 'SALE', -2),
      move(3, 'ORDER_CANCEL_RETURN', 1),
      move(4, 'WASTE_OUT', -1),
      move(5, 'DAMAGED_OUT', -1),
      move(6, 'INTERNAL_USE_OUT', -1),
      move(7, 'ADJUSTMENT_OUT', -1),
      move(8, 'EXPIRED_WRITE_OFF', -4),
    ]);
    expect(texts('movement-type')).toEqual([
      'Entrada',
      'Venta',
      'Devolución por cancelación',
      'Merma',
      'Producto dañado',
      'Consumo interno',
      'Ajuste',
      'Baja por vencimiento',
    ]);
    expect(texts('movement-qty')).toEqual(['+10', '−2', '+1', '−1', '−1', '−1', '−1', '−4']);
    const waste = root.querySelectorAll('[data-testid="detail-movement"]')[3].textContent ?? '';
    expect(waste).toContain('27/11/2026 10:30');
    expect(waste).toContain('Se cayó una jarra');
    expect(waste).toContain('Admin');
  });

  it('CA4 / reload: a write-off with the detail open refreshes its lots, movements and available', async () => {
    await openSangria();
    const available = () => root.querySelector('[data-testid="detail-available"]')?.textContent?.trim();
    const before = available();
    expect(before).toBeTruthy();

    // La baja se lanza por la acción secundaria de la vista, no desde el detalle.
    button('write-off-expired').click();
    await fixture.whenStable();
    button('confirm-accept').click();
    await settle();
    http.expectOne(WRITE_OFF_URL).flush({ lots: 1, units: 4 });
    await settle();
    await fixture.whenStable();
    await flushCatalog();

    const writtenOff: Lot = { ...LOTS[1], quantityAvailable: 0, status: 'CONSUMED' };
    http.expectOne(productLotsUrl(3)).flush([LOTS[0], writtenOff, LOTS[2]]);
    http
      .expectOne((r) => r.url === MOVEMENTS_URL && r.params.get('productId') === '3')
      .flush(pageOf([move(9, 'EXPIRED_WRITE_OFF', -4), ...MOVES]));
    await settle();
    await fixture.whenStable();

    expect(root.querySelector('[data-testid="lot-detail"]')).not.toBeNull();
    expect(texts('lot-status')).toEqual(['Consumido', 'Consumido', 'Vigente']);
    expect(texts('movement-type')[0]).toBe('Baja por vencimiento');
    expect(texts('movement-qty')[0]).toBe('−4');
    expect(available()).toBe(before);
  });

  it('CA4 / reload: the detail available follows the refreshed lots', async () => {
    await openSangria();
    fixture.componentInstance.reload();
    await flushCatalog();
    http.expectOne(productLotsUrl(3)).flush([{ ...LOTS[0], quantityAvailable: 2 }]);
    http.expectOne((r) => r.url === MOVEMENTS_URL).flush(pageOf(MOVES));
    await settle();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="detail-available"]')?.textContent?.trim()).toBe('2');
  });

  it('CA4 the close button and Escape close the detail; empty lists say so', async () => {
    await openSangria();
    root.querySelector<HTMLButtonElement>('[data-testid="lot-detail"] .close')!.click();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="lot-detail"]')).toBeNull();

    await openSangria([], []);
    const detail = root.querySelector('[data-testid="lot-detail"]')!;
    expect(detail.textContent).toContain('Sin lotes registrados.');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="lot-detail"]')).toBeNull();
  });

  // ------------------------------------------------------------------ HU-04 / HU-05 + recarga

  it('HU-04 CA1 "Registrar entrada" saves, shows the toast, closes and reloads the product view', async () => {
    const before = fixture.componentInstance.reloadTick();
    await openMovementForm('entry');
    expect(root.querySelector('[role="dialog"]')).not.toBeNull();

    optionsRequest().flush({
      content: [{ id: 9, name: 'Vino caliente', seasonName: 'Navidad', active: true }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    await settle();
    await fixture.whenStable();

    const select = root.querySelector<HTMLSelectElement>('#li-product')!;
    select.value = '9';
    select.dispatchEvent(new Event('change'));
    for (const [id, value] of [
      ['li-qty', '12'],
      ['li-exp', businessToday()],
      ['li-reason', 'Compra a proveedor'],
    ]) {
      const input = root.querySelector<HTMLInputElement | HTMLTextAreaElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    await fixture.whenStable();
    button('save-lot').click();
    await settle();

    http.expectOne(LOTS_URL).flush(CREATED, { status: 201, statusText: 'Created' });
    await settle();
    await fixture.whenStable();
    await flushCatalog(PRODUCTS, { ...SUMMARY, outOfStock: 0 });

    expect(toastsOf()).toEqual([['success', 'Lote registrado: 12 × Vino caliente']]);
    expect(root.querySelector('[role="dialog"]')).toBeNull();
    expect(fixture.componentInstance.reloadTick()).toBe(before + 1);
    expect(texts('inventory-out-count')).toEqual(['0']);
  });

  it('Cancelar closes the form without sending anything', async () => {
    await openMovementForm('entry');
    optionsRequest().flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
    await settle();
    await fixture.whenStable();

    Array.from(root.querySelectorAll<HTMLButtonElement>('.modal-actions .btn'))
      .find((b) => b.textContent?.includes('Cancelar'))!
      .click();
    await fixture.whenStable();

    expect(root.querySelector('[role="dialog"]')).toBeNull();
  });

  async function registerOutput(result: OutputResult): Promise<void> {
    await openMovementForm('output');
    expect(root.querySelector('[role="dialog"]')).not.toBeNull();
    optionsRequest().flush({
      content: [{ id: 3, name: 'Copa de Malbec', seasonName: null, available: 12, active: true }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    http.expectOne((r) => r.url === OUTPUT_TYPES_URL).flush([{ id: 1, name: 'Merma', active: true }]);
    await settle();
    await fixture.whenStable();

    for (const [id, value] of [
      ['lo-product', '3'],
      ['lo-type', '1'],
    ]) {
      const select = root.querySelector<HTMLSelectElement>(`#${id}`)!;
      select.value = value;
      select.dispatchEvent(new Event('input'));
      select.dispatchEvent(new Event('change'));
    }
    for (const [id, value] of [
      ['lo-qty', String(result.quantity)],
      ['lo-note', 'Merma de la noche'],
    ]) {
      const input = root.querySelector<HTMLInputElement | HTMLTextAreaElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    await fixture.whenStable();
    button('save-output').click();
    await settle();

    http.expectOne(OUTPUTS_URL).flush(result);
    await settle();
    await fixture.whenStable();
    await flushCatalog();
  }

  const OUTPUT: OutputResult = {
    productId: 3,
    productName: 'Copa de Malbec',
    type: 'MANUAL_OUT',
    outputTypeId: 1,
    outputTypeName: 'Merma',
    quantity: 5,
    consumed: [
      { lotId: 7, expiresOn: '2026-12-01', quantity: 3 },
      { lotId: 8, expiresOn: '2026-12-20', quantity: 2 },
    ],
    available: 7,
  };

  it('HU-05 CA1 a FEFO output split across lots says so in the toast, closes and reloads', async () => {
    const before = fixture.componentInstance.reloadTick();
    await registerOutput(OUTPUT);

    expect(toastsOf()).toEqual([['success', 'Salida registrada: 5 × Copa de Malbec (de 2 lotes)']]);
    expect(root.querySelector('[role="dialog"]')).toBeNull();
    expect(fixture.componentInstance.reloadTick()).toBe(before + 1);
  });

  it('HU-05 CA2 an output from a single lot shows "Salida registrada: N × Producto"', async () => {
    await registerOutput({ ...OUTPUT, quantity: 2, consumed: [{ lotId: 7, expiresOn: '2026-12-01', quantity: 2 }] });

    expect(toastsOf()).toEqual([['success', 'Salida registrada: 2 × Copa de Malbec']]);
  });

  it('HU-25 CA1 the "Tipos de salida" button opens the management dialog and loads all the types', async () => {
    button('open-output-types').click();
    await fixture.whenStable();
    const request = http.expectOne((r) => r.url === OUTPUT_TYPES_URL);
    expect(request.request.params.has('active')).toBe(false);
    request.flush([{ id: 1, name: 'Merma', active: true }]);
    await settle();
    await fixture.whenStable();
    expect(root.querySelector('[aria-labelledby="output-type-modal-title"]')).not.toBeNull();
    expect(root.querySelectorAll('[data-testid="output-type-row"]').length).toBe(1);
  });

  async function askWriteOff(): Promise<void> {
    button('write-off-expired').click();
    await fixture.whenStable();
  }

  it('HU-05 CA3 "Dar de baja vencidos" asks with the app dialog; Cancelar does not call the endpoint', async () => {
    const nativeConfirm = vi.spyOn(window, 'confirm');
    await askWriteOff();

    const dialog = root.querySelector('[role="alertdialog"]');
    expect(dialog?.textContent).toContain(WRITE_OFF_CONFIRM);
    expect(button('confirm-cancel').textContent?.trim()).toBe('Cancelar');
    expect(button('confirm-accept').textContent?.trim()).toBe('Dar de baja');

    button('confirm-cancel').click();
    await fixture.whenStable();

    http.expectNone(WRITE_OFF_URL);
    expect(root.querySelector('[role="alertdialog"]')).toBeNull();
    expect(nativeConfirm).not.toHaveBeenCalled();
    expect(toastsOf()).toEqual([]);
  });

  it('HU-05 CA3 confirming writes off the expired lots, shows lots and units and reloads', async () => {
    const before = fixture.componentInstance.reloadTick();
    await askWriteOff();
    button('confirm-accept').click();
    await settle();

    const request = http.expectOne(WRITE_OFF_URL);
    expect(request.request.method).toBe('POST');
    request.flush({ lots: 2, units: 9 });
    await settle();
    await fixture.whenStable();
    await flushCatalog();

    expect(toastsOf()).toEqual([['success', 'Se dieron de baja 2 lote(s), 9 unidad(es).']]);
    expect(root.querySelector('[role="alertdialog"]')).toBeNull();
    expect(fixture.componentInstance.reloadTick()).toBe(before + 1);
  });

  it('HU-05 CA3 with no expired lots it says "No hay lotes vencidos."', async () => {
    await askWriteOff();
    button('confirm-accept').click();
    await settle();

    http.expectOne(WRITE_OFF_URL).flush({ lots: 0, units: 0 });
    await settle();
    await fixture.whenStable();

    expect(toastsOf()).toEqual([['info', NO_EXPIRED_LOTS]]);
  });

  it('HU-05 CA3 a failed write-off is shown as an error toast', async () => {
    await askWriteOff();
    button('confirm-accept').click();
    await settle();

    http
      .expectOne(WRITE_OFF_URL)
      .flush({ status: 403, detail: 'No tienes permiso.' }, { status: 403, statusText: 'Forbidden' });
    await settle();
    await fixture.whenStable();

    expect(toastsOf()).toEqual([['error', 'No tienes permiso.']]);
  });

  it('HU-26 CA1 "Exportar movimientos (CSV)" downloads the current month movements', async () => {
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn().mockReturnValue('blob:csv'), revokeObjectURL: vi.fn() }));
    let downloaded = '';
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      downloaded = this.download;
    });

    button('export-movements-csv').click();
    await settle();
    const request = http.expectOne((r) => r.url === `${EXPORT_URL}/movements.csv`);
    expect(request.request.params.get('month')).toBe(businessToday().slice(0, 7));
    request.flush(new Blob(['x']), { headers: { 'Content-Disposition': 'attachment; filename="movimientos-la-cava-a_b.csv"' } });
    await settle();

    expect(downloaded).toBe('movimientos-la-cava-a_b.csv');
  });

  it('HU-26 a failing movements export shows a toast', async () => {
    button('export-movements-csv').click();
    await settle();
    http.expectOne((r) => r.url === `${EXPORT_URL}/movements.csv`).flush(new Blob(['x']), { status: 500, statusText: 'x' });
    await settle();
    await fixture.whenStable();

    expect(toastsOf()).toEqual([['error', 'No se pudo exportar el CSV.']]);
  });

  it('S11 the product view does not request the old lot table endpoint', () => {
    http.expectNone((r) => r.url === INVENTORY_URL);
  });

  // ------------------------------------------------------------------ T5-vis · alineación visual con la demo

  it('T5-vis A the products tab has a single header with the primary button and no duplicated eyebrow', () => {
    expect(root.querySelectorAll('h2').length).toBe(1);
    expect(texts('inventory-title')).toEqual(['Inventario']);
    expect(texts('inventory-subtitle')).toEqual(['Administra tus productos y controla las existencias de La Cava.']);
    expect(texts('new-product')).toEqual(['＋ Nuevo producto']);
    expect(root.querySelector('.eyebrow')).toBeNull();
    expect(root.textContent).not.toContain('La Cava · Copas y tablas');
    expect(root.querySelector('[data-testid="register-movement"]')).toBeNull();
  });

  it('T5-vis A the header «Nuevo producto» opens the product form', async () => {
    button('new-product').click();
    await fixture.whenStable();
    expect(root.querySelector('#product-modal-title')?.textContent?.trim()).toBe('Nuevo producto');
    expect(root.querySelectorAll('[data-testid="new-product"]').length).toBe(1);
  });

  it('T5-vis A the movements tab has a single header, the primary button and no back button', async () => {
    await openHistory();
    expect(root.querySelectorAll('h2').length).toBe(1);
    expect(texts('inventory-title')).toEqual(['Movimientos']);
    expect(texts('inventory-subtitle')).toEqual([
      'Registra entradas, salidas y ajustes; consulta la trazabilidad completa de cada cambio de existencia.',
    ]);
    expect(texts('register-movement')).toEqual(['＋ Registrar movimiento']);
    expect(root.querySelector('.eyebrow')).toBeNull();
    expect(root.querySelector('[data-testid="close-movement-history"]')).toBeNull();
    expect(root.querySelector('[data-testid="new-product"]')).toBeNull();
  });

  it('T5-vis A the categories tab shows its own header and «Nueva categoría» focuses the inline form', async () => {
    await openCategoriesTab();
    expect(texts('inventory-title')).toEqual(['Categorías']);
    expect(texts('inventory-subtitle')).toEqual(['Organiza y administra las categorías de los productos de La Cava.']);
    expect(texts('new-category')).toEqual(['＋ Nueva categoría']);
    button('new-category').click();
    expect(document.activeElement).toBe(root.querySelector('#cat-new'));
  });

  it('T5-vis B the secondary actions stay visible on Productos and Movimientos but not on Categorías', async () => {
    const ids = ['write-off-expired', 'open-output-types', 'export-movements-csv'];
    for (const id of ids) expect(root.querySelector(`[data-testid="${id}"]`)).not.toBeNull();
    await openHistory();
    for (const id of ids) expect(root.querySelector(`[data-testid="${id}"]`)).not.toBeNull();
    await openCategoriesTab();
    for (const id of ids) expect(root.querySelector(`[data-testid="${id}"]`)).toBeNull();
  });

  it('T5-vis B «Registrar movimiento» opens the kind selector without a preselected product', async () => {
    await openHistory();
    button('register-movement').click();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-chooser"]')).not.toBeNull();
    expect(root.querySelector('[data-testid="movement-chooser-product"]')).toBeNull();
    expect(texts('movement-choice-entry')).toEqual(['Registrar entrada']);
    expect(texts('movement-choice-output')).toEqual(['Registrar salida']);
    expect(texts('movement-choice-adjustment')).toEqual(['Ajustar existencia']);

    button('movement-choice-entry').click();
    await fixture.whenStable();
    optionsRequest().flush({
      content: [{ id: 9, name: 'Vino caliente', seasonName: null, available: 5, active: true }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    await settle();
    await fixture.whenStable();
    const select = root.querySelector<HTMLSelectElement>('#li-product')!;
    expect(select.value).toBe('');
    select.value = '9';
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(texts('current-stock')).toEqual(['Existencia actual: 5']);
  });

  it('T5-vis C the product cards use the demo labels and notes', () => {
    const cards = root.querySelector('[data-testid="inventory-product-stats"]')!.textContent!;
    for (const text of [
      'Productos registrados',
      'Productos activos',
      'Existencias disponibles',
      'Con stock por encima del mínimo',
      'Stock bajo',
      'Requieren reabastecimiento',
      'Agotados',
      'Sin unidades disponibles',
    ]) {
      expect(cards).toContain(text);
    }
    expect(root.querySelectorAll('[data-testid="inventory-product-stats"] .card-dot').length).toBe(4);
  });

  it('T5-vis C the movement cards use the demo labels and notes', async () => {
    await openHistory();
    const cards = root.querySelector('[data-testid="movement-summary"]')!.textContent!;
    for (const text of [
      'Entradas registradas',
      'Movimientos de entrada',
      'Salidas registradas',
      'Salidas manuales y ventas',
      'Ajustes registrados',
      'Correcciones de existencia',
      'Total de movimientos',
      'Historial disponible',
    ]) {
      expect(cards).toContain(text);
    }
    expect(root.querySelectorAll('[data-testid="movement-summary"] .dot').length).toBe(4);
  });

  it('T5-vis D the history panel has the demo title, description, read-only pill, footer and notice', async () => {
    await openHistory([mv({ id: 1 }), mv({ id: 2 })]);
    const panel = root.querySelector('.history-card')!;
    expect(panel.querySelector('h3')?.textContent?.trim()).toBe('Historial de movimientos');
    expect(panel.textContent).toContain(
      'Registro cronológico de todas las entradas, salidas, ventas directas y ajustes de inventario.',
    );
    expect(panel.querySelector('.pill')?.textContent?.trim()).toBe('Solo lectura · Trazabilidad');
    expect(panel.textContent).not.toContain('Historial consultable');
    expect(texts('movement-count')).toEqual(['Mostrando 2 de 2 movimientos']);
    const hint = texts('movement-hint')[0]!;
    expect(hint).toContain('Importante:');
    expect(hint).toContain('Los datos se guardan en la base de datos.');
    expect(hint).not.toContain('navegador');
  });

  it('T5-vis G the products panel shows the footer count and the inventory notice', () => {
    expect(texts('inventory-products-count')[0]).toContain('Mostrando 4 de 4 productos');
    expect(texts('inventory-hint')).toEqual([
      'El inventario controla productos y cantidades. No calcula recetas, ingredientes por plato ni costos de preparación.',
    ]);
  });

  it('T5-vis G each product row keeps the secondary actions «Ver lotes» and «Retirar de la carta»', () => {
    const row = productRows()[0];
    expect(row.querySelector('[data-testid="view-product-lots"]')?.textContent?.trim()).toBe('Ver lotes');
    expect(row.querySelector('[data-testid="toggle-active"]')?.textContent?.trim()).toBe('Retirar de la carta');
    expect(row.querySelector('[data-testid="inventory-product-presentation"]')?.textContent?.trim()).toBe('Botella 750 ml');
  });

  it('T5-vis E the type is a coloured pill and the quantity keeps a coherent colour and sign', async () => {
    await openHistory([
      mv({ id: 1, type: 'LOT_IN', quantity: 5 }),
      mv({ id: 2, type: 'MANUAL_OUT', outputTypeName: 'Merma', quantity: -2 }),
      mv({ id: 3, type: 'SALE', quantity: -1, origin: 'ORDERS', orderId: 7 }),
      mv({ id: 4, type: 'ADJUSTMENT', quantity: 3 }),
      mv({ id: 5, type: 'ADJUSTMENT', quantity: -3 }),
      mv({ id: 6, type: 'ORDER_CANCEL_RETURN', quantity: 1, origin: 'ORDERS', orderId: 7 }),
    ]);
    const rows = historyRows();
    const pill = (row: HTMLElement) => row.querySelector('[data-label="Tipo"] span')!.className;
    const qty = (row: HTMLElement) => row.querySelector('[data-label="Cantidad"] span')!;
    expect(rows.map(pill)).toEqual([
      'movement-type movement-in',
      'movement-type movement-out',
      'movement-type movement-sale',
      'movement-type movement-adjust',
      'movement-type movement-adjust',
      'movement-type movement-in',
    ]);
    expect(rows.map((r) => qty(r).textContent!.trim())).toEqual(['+5', '−2', '−1', '+3', '−3', '+1']);
    expect(rows.map((r) => qty(r).className)).toEqual([
      'quantity qty-in',
      'quantity qty-out',
      'quantity qty-out',
      'quantity qty-adjust',
      'quantity qty-adjust',
      'quantity qty-in',
    ]);
  });

  it('T5-vis E the row shows the date with the time below and the origin as a grey subtext of the product', async () => {
    await openHistory([mv({ id: 1, origin: 'ORDERS', type: 'SALE', quantity: -1, orderId: 7 })]);
    const row = historyRows()[0];
    expect(row.querySelector('[data-label="Fecha y hora"]')?.textContent).toContain('27/11/2026');
    expect(row.querySelector('[data-label="Fecha y hora"] .secondary')?.textContent?.trim()).toBe('10:30');
    expect(row.querySelector('[data-label="Producto"] .secondary')?.textContent?.trim()).toBe('Pedido #7');
    const headers = Array.from(root.querySelectorAll('[data-testid="movement-table"] th')).map((h) => h.textContent?.trim());
    expect(headers).toEqual([
      'Fecha y hora',
      'Producto',
      'Tipo',
      'Cantidad',
      'Existencia anterior',
      'Existencia nueva',
      'Motivo / referencia',
      'Usuario',
    ]);
  });

  it('T5-vis F a focusable row opens «Detalle del movimiento» with Enter and returns the focus on Escape', async () => {
    await openHistory([
      mv({ id: 1, type: 'SALE', quantity: -2, origin: 'ORDERS', orderId: 7, lotId: 8, previousStock: 5, newStock: 3, note: 'Venta', userName: 'Laura' }),
    ]);
    const row = historyRows()[0];
    expect(row.getAttribute('role')).toBe('button');
    expect(row.getAttribute('tabindex')).toBe('0');
    row.focus();
    row.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await fixture.whenStable();

    const dialog = root.querySelector('[data-testid="movement-detail"]')!;
    expect(dialog.getAttribute('role')).toBe('dialog');
    expect(dialog.querySelector('h3')?.textContent?.trim()).toBe('Detalle del movimiento');
    expect(texts('detail-date')).toEqual(['27/11/2026 10:30']);
    expect(texts('detail-product')).toEqual(['Sangría']);
    expect(texts('detail-type')).toEqual(['Venta']);
    expect(root.querySelector('[data-testid="detail-type"]')!.className).toContain('movement-sale');
    expect(texts('detail-quantity')).toEqual(['−2']);
    expect(texts('detail-previous')).toEqual(['5']);
    expect(texts('detail-new')).toEqual(['3']);
    expect(texts('detail-note')).toEqual(['Venta']);
    expect(texts('detail-origin')).toEqual(['Pedido #7']);
    expect(texts('detail-lot')).toEqual(['Lote #8']);
    expect(texts('detail-user')).toEqual(['Laura']);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-detail"]')).toBeNull();
    expect(document.activeElement).toBe(row);
  });

  it('T5-vis F Space and click open the detail; the close button closes it; manual outputs show their output type', async () => {
    await openHistory([mv({ id: 1, type: 'MANUAL_OUT', outputTypeName: 'Cortesía', quantity: -1, origin: 'INVENTORY' })]);
    const row = historyRows()[0];
    row.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-detail"]')).not.toBeNull();
    expect(texts('detail-output-type')).toEqual(['Cortesía']);
    expect(texts('detail-origin')).toEqual(['Inventario manual']);
    expect(root.querySelector('[data-testid="detail-lot"]')).toBeNull();
    button('movement-detail-close').click();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-detail"]')).toBeNull();

    row.click();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="movement-detail"]')).not.toBeNull();
  });

  it('T5-vis I the output form shows the current stock in a highlighted block', async () => {
    await openMovementForm('output');
    optionsRequest().flush({
      content: [{ id: 3, name: 'Copa de Malbec', seasonName: null, available: 12, active: true }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    http.expectOne((r) => r.url === OUTPUT_TYPES_URL).flush([]);
    await settle();
    await fixture.whenStable();
    const select = root.querySelector<HTMLSelectElement>('#lo-product')!;
    select.value = '3';
    select.dispatchEvent(new Event('input'));
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(root.querySelector('.stock-block')?.textContent?.trim()).toBe('Disponible: 12');
  });
});
