import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { businessToday } from '../../shared/dates/business-date';
import { Product } from './product.model';
import {
  LOT_EXPIRY_REQUIRED,
  LOT_EXPIRY_PAST,
  PRICE_REQUIRED,
  ProductForm,
  SEASON_UNTIL_REQUIRED,
} from './product-form';
import { PRODUCTS_URL } from './products.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

/** Fecha 'YYYY-MM-DD' desplazada `days` días desde hoy (zona del negocio). */
function dayFromToday(days: number): string {
  return businessToday(new Date(Date.now() + days * 86_400_000));
}

const EXISTING: Product = {
  id: 7,
  name: 'Copa de Malbec',
  categoryId: 2,
  categoryName: 'Vinos',
  price: 22000,
  description: 'Copa de la casa',
  icon: '🍷',
  minStock: 6,
  active: true,
  seasonName: null,
  seasonUntil: null,
  available: 18,
  state: 'ON_MENU',
  orderable: true,
  blockReason: null,
};

describe('ProductForm', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<ProductForm>;
  let root: HTMLElement;
  let saved: Product[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ProductForm],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(
    product: Product | null = null,
    categories: { id: number; name: string; active?: boolean; description?: string | null }[] = [
      { id: 1, name: 'Cervezas' },
      { id: 2, name: 'Vinos' },
    ],
    inventoryMode = false,
  ): Promise<void> {
    fixture = TestBed.createComponent(ProductForm);
    fixture.componentRef.setInput('product', product);
    fixture.componentRef.setInput('inventoryMode', inventoryMode);
    fixture.componentRef.setInput('categories', categories);
    saved = [];
    fixture.componentInstance.saved.subscribe((p) => saved.push(p));
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  }

  function type(id: string, value: string): void {
    const input = root.querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  function pick(id: string, value: string): void {
    const select = root.querySelector<HTMLSelectElement>(`#${id}`)!;
    select.value = value;
    select.dispatchEvent(new Event('input'));
  }

  function toggle(section: 'season' | 'lot'): void {
    root.querySelector<HTMLButtonElement>(`[data-testid="toggle-${section}"]`)!.click();
    fixture.detectChanges();
  }

  /** The recipe and combo editors (product without stock control) load their data on init. */
  async function flushRecipeEditor(
    productId: number,
    recipeLines: unknown[] = [],
    combo: { components: unknown[]; groups: unknown[] } = { components: [], groups: [] },
  ): Promise<void> {
    http
      .expectOne((r) => r.url === PRODUCTS_URL && r.params.get('tracksStock') === 'true')
      .flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
    http.expectOne(`${PRODUCTS_URL}/${productId}/recipe`).flush({ productId, lines: recipeLines });
    http
      .expectOne((r) => r.url === PRODUCTS_URL && r.params.get('sellable') === 'true')
      .flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
    http.expectOne(`${PRODUCTS_URL}/${productId}/combo`).flush(combo);
    await settle();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function save(): Promise<void> {
    root.querySelector<HTMLButtonElement>('[data-testid="save-product"]')!.click();
    await settle();
    await fixture.whenStable();
  }

  function errorText(field: string): string {
    return root.querySelector(`[data-testid="error-${field}"]`)?.textContent?.trim() ?? '';
  }

  function fillRequired(): void {
    type('pf-name', '  Tabla de quesos  ');
    pick('pf-category', '1');
    type('pf-price', '38000');
    type('pf-desc', 'Quesos madurados');
  }

  it('CA1 CA3 creates a product choosing the category from the list and sends categoryId (CA4: no initialLot without quantity)', async () => {
    await render();
    const options = Array.from(root.querySelectorAll<HTMLOptionElement>('#pf-category option'));
    expect(root.querySelector('#pf-category')?.tagName).toBe('SELECT');
    expect(options.map((o) => o.textContent?.trim())).toEqual(['Selecciona una categoría', 'Cervezas', 'Vinos']);
    fillRequired();
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      name: 'Tabla de quesos',
      categoryId: 1,
      price: 38000,
      sellable: true,
      tracksStock: true,
      requiresRecipe: false,
      controlUnit: 'Unidad',
      portionKind: null,
      portionsPerPresentation: null,
      description: 'Quesos madurados',
      seasonName: null,
      seasonUntil: null,
    });
    expect('initialLot' in req.request.body).toBe(false);
    const created = { ...EXISTING, id: 9, name: 'Tabla de quesos' };
    req.flush(created, { status: 201, statusText: 'Created' });
    await settle();

    expect(saved).toEqual([created]);
  });

  it('D82 "Controla existencias en Inventario" is checked by default; unchecked it hides the initial lot, sends tracksStock=false and no initialLot', async () => {
    await render(null, undefined, true);
    const check = root.querySelector<HTMLInputElement>('[data-testid="tracks-stock-check"]')!;
    expect(check.checked).toBe(true);
    expect(root.textContent).toContain('Desmárcala para combos y productos que se venden sin stock');
    expect(root.querySelector('[data-testid="initial-lot"]')).not.toBeNull();

    fillRequired();
    toggle('lot');
    type('pf-qty', '5');
    check.click();
    fixture.detectChanges();
    expect(root.querySelector('[data-testid="initial-lot"]')).toBeNull();
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body.tracksStock).toBe(false);
    expect('initialLot' in req.request.body).toBe(false);
    req.flush({ ...EXISTING, id: 9, tracksStock: false }, { status: 201, statusText: 'Created' });
    await settle();
    expect(saved.length).toBe(1);
  });

  it('D82 editing a product that does not control stock shows the checkbox unchecked and keeps it in the PUT', async () => {
    await render({ ...EXISTING, tracksStock: false });
    await flushRecipeEditor(7);
    expect(root.querySelector<HTMLInputElement>('[data-testid="tracks-stock-check"]')!.checked).toBe(false);
    await save();

    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(req.request.body.tracksStock).toBe(false);
    req.flush({ ...EXISTING, tracksStock: false });
    await settle();
  });

  it('D80 "Se vende en el Menú" is checked by default; unchecked it hides the season and sends sellable=false', async () => {
    await render(null, undefined, true);
    const check = root.querySelector<HTMLInputElement>('[data-testid="sellable-check"]')!;
    expect(check.checked).toBe(true);
    expect(root.textContent).toContain('Desmárcala para insumos que solo se controlan en Inventario');
    expect(root.querySelector('[data-testid="toggle-season"]')).not.toBeNull();

    fillRequired();
    check.click();
    fixture.detectChanges();
    expect(root.querySelector('[data-testid="toggle-season"]')).toBeNull();
    expect(root.querySelector('label[for="pf-price"]')?.textContent).toContain('*'); // el precio sigue siendo obligatorio
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body.sellable).toBe(false);
    expect(req.request.body.price).toBe(38000);
    expect(req.request.body.seasonName).toBeNull();
    req.flush({ ...EXISTING, id: 10, sellable: false }, { status: 201, statusText: 'Created' });
    await settle();
  });

  it('D80 a product opened from Inventory can be created as a supply (checkbox visible, stock minimum shown)', async () => {
    await render(null, undefined, true);
    expect(root.querySelector('[data-testid="sellable-check"]')).not.toBeNull();
    expect(root.querySelector('#pf-min')).not.toBeNull();
  });

  it('D80 editing reflects the sellable flag of the product', async () => {
    await render({ ...EXISTING, sellable: false });
    expect(root.querySelector<HTMLInputElement>('[data-testid="sellable-check"]')!.checked).toBe(false);
  });

  it('CA1 edits a product with PUT and without the initial lot section', async () => {
    await render(EXISTING, undefined, true);
    expect(root.querySelector<HTMLInputElement>('#pf-name')!.value).toBe('Copa de Malbec');
    expect(root.querySelector('[data-testid="initial-lot"]')).toBeNull();

    type('pf-price', '24000');
    toggle('season');
    type('pf-season', 'Navidad');
    type('pf-until', '2099-12-31');
    await save();

    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      name: 'Copa de Malbec',
      categoryId: 2,
      price: 24000,
      sellable: true,
      tracksStock: true,
      requiresRecipe: false,
      controlUnit: 'Unidad',
      portionKind: null,
      portionsPerPresentation: null,
      purchasePresentation: '',
      purchaseCost: null,
      supplier: '',
      description: 'Copa de la casa',
      icon: '🍷',
      minStock: 6,
      seasonName: 'Navidad',
      seasonUntil: '2099-12-31',
    });
    req.flush({ ...EXISTING, price: 24000 });
    await settle();
    expect(saved.length).toBe(1);
  });

  it('shows and saves the inventory details while keeping a real menu price', async () => {
    await render(null, undefined, true);

    for (const id of ['pf-control-unit', 'pf-purchase-presentation', 'pf-purchase-cost', 'pf-supplier']) {
      expect(root.querySelector(`#${id}`), `expected visible field #${id}`).not.toBeNull();
    }
    fillRequired();
    pick('pf-control-unit', 'Botella');
    type('pf-purchase-presentation', 'Caja de 6 botellas');
    type('pf-purchase-cost', '12000');
    type('pf-supplier', 'Distribuidora local');
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body).toMatchObject({
      price: 38000,
      controlUnit: 'Botella',
      purchasePresentation: 'Caja de 6 botellas',
      purchaseCost: 12000,
      supplier: 'Distribuidora local',
    });
    req.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();
  });

  describe('Menú: oculta datos de compra, temporada y lote inicial', () => {
    const HIDDEN = ['pf-purchase-cost', 'pf-purchase-presentation', 'pf-supplier', 'pf-season', 'pf-until', 'pf-qty', 'pf-exp'];
    const PURCHASED: Product = {
      ...EXISTING,
      purchaseCost: 9500,
      purchasePresentation: 'Caja x6',
      supplier: 'Distribuidora local',
      seasonName: 'Navidad',
      seasonUntil: '2099-12-31',
    };

    function expectNoHiddenFields(): void {
      for (const id of HIDDEN) expect(root.querySelector(`#${id}`), `#${id} must not exist`).toBeNull();
      expect(root.querySelector('[data-testid="toggle-season"]')).toBeNull();
      expect(root.querySelector('[data-testid="toggle-lot"]')).toBeNull();
      expect(root.querySelector('[data-testid="initial-lot"]')).toBeNull();
      const text = root.textContent ?? '';
      for (const label of ['Costo de compra', 'Presentación de compra', 'Lugar de compra', 'Temporada', 'Lote inicial']) {
        expect(text).not.toContain(label);
      }
      for (const id of ['pf-name', 'pf-category', 'pf-control-unit', 'pf-sellable', 'pf-tracks-stock', 'pf-price', 'pf-desc']) {
        expect(root.querySelector(`#${id}`), `#${id} must stay`).not.toBeNull();
      }
    }

    it('Menú create: the five fields are not rendered (not empty, not disabled) and the body omits purchase data and lot', async () => {
      await render();
      expectNoHiddenFields();
      fillRequired();
      await save();
      const req = http.expectOne(PRODUCTS_URL);
      for (const key of ['purchaseCost', 'purchasePresentation', 'supplier', 'initialLot', 'minStock']) {
        expect(key in req.request.body, key).toBe(false);
      }
      expect(req.request.body.seasonName).toBeNull();
      req.flush(EXISTING, { status: 201, statusText: 'Created' });
      await settle();
    });

    it('Menú edit: the five fields are not rendered and stored purchase data is not sent, so it is preserved', async () => {
      await render(PURCHASED);
      expectNoHiddenFields();
      type('pf-price', '25000');
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      for (const key of ['purchaseCost', 'purchasePresentation', 'supplier']) {
        expect(key in req.request.body, key).toBe(false);
      }
      // La temporada guardada se reenvía intacta (el backend la borraría si faltara).
      expect(req.request.body.seasonName).toBe('Navidad');
      expect(req.request.body.seasonUntil).toBe('2099-12-31');
      expect(req.request.body.price).toBe(25000);
      req.flush(PURCHASED);
      await settle();
    });

    it('Menú edit: unchecking "Se vende en el Menú" does not erase the stored season', async () => {
      await render(PURCHASED);
      root.querySelector<HTMLInputElement>('[data-testid="sellable-check"]')!.click();
      fixture.detectChanges();
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body.sellable).toBe(false);
      expect(req.request.body.seasonName).toBe('Navidad');
      req.flush(PURCHASED);
      await settle();
    });

    it('Menú: validation of the kept fields still works', async () => {
      await render();
      await save();
      http.expectNone(PRODUCTS_URL);
      expect(errorText('name')).toBe('Ingresa el nombre del producto.');
      expect(errorText('categoryId')).toBe('Selecciona la categoría.');
      expect(errorText('price')).toBe(PRICE_REQUIRED);
    });

    it('Menú create with a product without stock control keeps the recipe note and submits without hidden fields', async () => {
      await render();
      fillRequired();
      root.querySelector<HTMLInputElement>('[data-testid="tracks-stock-check"]')!.click();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="recipe-create-note"]')).not.toBeNull();
      await save();
      const req = http.expectOne(PRODUCTS_URL);
      expect(req.request.body.tracksStock).toBe(false);
      expect('initialLot' in req.request.body).toBe(false);
      req.flush({ ...EXISTING, id: 9, tracksStock: false }, { status: 201, statusText: 'Created' });
      await settle();
    });

    it('Inventario edit: the five fields are still rendered and the stored purchase data is sent back', async () => {
      await render(PURCHASED, undefined, true);
      for (const id of ['pf-purchase-cost', 'pf-purchase-presentation', 'pf-supplier', 'pf-season', 'pf-until']) {
        expect(root.querySelector(`#${id}`), `#${id}`).not.toBeNull();
      }
      expect(root.querySelector<HTMLInputElement>('#pf-purchase-cost')!.value).toBe('9500');
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body).toMatchObject({
        purchaseCost: 9500,
        purchasePresentation: 'Caja x6',
        supplier: 'Distribuidora local',
        seasonName: 'Navidad',
      });
      req.flush(PURCHASED);
      await settle();
    });

    it('Inventario create: Lote inicial and the purchase fields are rendered', async () => {
      await render(null, undefined, true);
      for (const id of ['pf-purchase-cost', 'pf-purchase-presentation', 'pf-supplier']) {
        expect(root.querySelector(`#${id}`), `#${id}`).not.toBeNull();
      }
      expect(root.querySelector('[data-testid="initial-lot"]')).not.toBeNull();
      expect(root.querySelector('[data-testid="toggle-season"]')).not.toBeNull();
    });
  });

  it('does not offer inactive categories for a new product', async () => {
    await render();
    fixture.componentRef.setInput('categories', [
      { id: 1, name: 'Cervezas', active: true },
      { id: 2, name: 'Vinos', active: true },
      { id: 3, name: 'Descontinuada', active: false },
    ]);
    fixture.detectChanges();

    const options = Array.from(root.querySelectorAll<HTMLOptionElement>('#pf-category option'));
    expect(options.map((option) => option.value)).not.toContain('3');
  });

  it('preserves an existing inactive-category association but allows reassignment to an active category', async () => {
    await render({ ...EXISTING, categoryId: 3, categoryName: 'Descontinuada' }, [
      { id: 1, name: 'Cervezas', active: true },
      { id: 2, name: 'Vinos', active: true },
      { id: 3, name: 'Descontinuada', active: false },
    ]);

    const select = root.querySelector<HTMLSelectElement>('#pf-category')!;
    expect(select.value).toBe('3');
    expect(select.querySelector<HTMLOptionElement>('option[value="3"]')?.disabled).toBe(true);
    pick('pf-category', '1');
    await save();
    const request = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(request.request.body.categoryId).toBe(1);
    request.flush({ ...EXISTING, categoryId: 1, categoryName: 'Cervezas' });
    await settle();
  });

  it('keeps product stock read-only while editing', async () => {
    await render(EXISTING);

    expect(root.querySelector('[data-testid="initial-lot"]')).toBeNull();
    expect(root.querySelector('#pf-stock')).toBeNull();
    expect(root.querySelector('[data-testid="product-stock"]')).toBeNull();
  });

  it('CA1 shows the 409 duplicate-name error on the name field', async () => {
    await render();
    fillRequired();
    await save();

    http
      .expectOne(PRODUCTS_URL)
      .flush(
        { status: 409, detail: 'Ya existe un producto con ese nombre.' },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    await fixture.whenStable();

    expect(errorText('name')).toBe('Ya existe un producto con ese nombre.');
    expect(saved).toEqual([]);
  });

  it('a 409 other than duplicate name goes to a toast, not to the name field', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
    await render();
    fillRequired();
    await save();

    http
      .expectOne(PRODUCTS_URL)
      .flush({ status: 409, detail: 'Conflicto de versión.' }, { status: 409, statusText: 'Conflict' });
    await settle();
    await fixture.whenStable();

    expect(errorText('name')).toBe('');
    expect(toast).toHaveBeenCalledWith('Conflicto de versión.');
  });

  it('rejects a decimal initial lot quantity with a clear message and does not submit', async () => {
    await render(null, undefined, true);
    fillRequired();
    toggle('lot');
    type('pf-qty', '2.5');
    type('pf-exp', dayFromToday(30));
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('lotQuantity')).toBe('La cantidad debe ser un número entero.');
  });

  it('maps 400 errors[] to their fields and shows unknown ones as a toast', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
    await render(null, undefined, true);
    fillRequired();
    await save();

    http.expectOne(PRODUCTS_URL).flush(
      {
        status: 400,
        detail: 'Hay datos inválidos.',
        errors: [
          { field: 'price', message: 'El precio debe ser mayor que cero.' },
          { field: 'initialLot.expiresOn', message: 'La fecha de vencimiento es obligatoria.' },
          { field: 'other', message: 'Otro problema.' },
        ],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    await fixture.whenStable();

    expect(errorText('price')).toBe('El precio debe ser mayor que cero.');
    expect(errorText('lotExpiresOn')).toBe('La fecha de vencimiento es obligatoria.');
    expect(toast).toHaveBeenCalledWith('Otro problema.');
  });

  it('shows other server errors as a toast', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
    await render();
    fillRequired();
    await save();

    http.expectOne(PRODUCTS_URL).flush({ status: 500, detail: 'Error interno.' }, { status: 500, statusText: 'Error' });
    await settle();

    expect(toast).toHaveBeenCalledWith('Error interno.');
  });

  it('does not call the API with the required fields empty', async () => {
    await render();
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('name')).toBe('Ingresa el nombre del producto.');
    expect(errorText('categoryId')).toBe('Selecciona la categoría.');
    expect(errorText('price')).toBe(PRICE_REQUIRED);
  });

  it('rejects a price of zero', async () => {
    await render();
    fillRequired();
    type('pf-price', '0');
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('price')).toBe(PRICE_REQUIRED);
  });

  it('S17 rejects a fractional minimum stock under the whole-unit inventory rule (Inventario)', async () => {
    await render(null, undefined, true);
    fillRequired();
    type('pf-min', '1.5');
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('minStock')).toBe('El stock mínimo debe ser un número entero.');
  });

  it('S17 rejects a negative minimum stock (Inventario)', async () => {
    await render(null, undefined, true);
    fillRequired();
    type('pf-min', '-2');
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('minStock')).toBe('El stock mínimo no puede ser negativo.');
  });

  it('S17 Menu mode hides «Stock mínimo» and never sends minStock (create and edit)', async () => {
    await render();
    expect(root.querySelector('#pf-min')).toBeNull();
    expect(root.textContent).not.toContain('Stock mínimo');
    fillRequired();
    await save();
    const create = http.expectOne(PRODUCTS_URL);
    expect('minStock' in create.request.body).toBe(false);
    create.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();

    await render(EXISTING);
    expect(root.querySelector('#pf-min')).toBeNull();
    await save();
    const edit = http.expectOne(`${PRODUCTS_URL}/7`);
    expect('minStock' in edit.request.body).toBe(false);
    edit.flush(EXISTING);
    await settle();
  });

  it('S17 Inventario: the minimum is optional, empty by default, with help text and no asterisk', async () => {
    await render(null, undefined, true);
    const input = root.querySelector<HTMLInputElement>('#pf-min')!;
    expect(input.value).toBe('');
    expect(root.querySelector('label[for="pf-min"]')?.textContent?.trim()).toBe('Stock mínimo');
    expect(root.querySelector('[data-testid="min-stock-help"]')?.textContent).toContain('Opcional');
    fillRequired();
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body.minStock).toBe(0);
    req.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();
  });

  it('S17 Inventario: a typed minimum is sent as typed and an existing 0 is shown empty', async () => {
    await render(null, undefined, true);
    fillRequired();
    type('pf-min', '4');
    await save();
    const create = http.expectOne(PRODUCTS_URL);
    expect(create.request.body.minStock).toBe(4);
    create.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();

    await render({ ...EXISTING, minStock: 0 }, undefined, true);
    expect(root.querySelector<HTMLInputElement>('#pf-min')!.value).toBe('');
    await render(EXISTING, undefined, true);
    expect(root.querySelector<HTMLInputElement>('#pf-min')!.value).toBe('6');
    await save();
    const edit = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(edit.request.body.minStock).toBe(6);
    edit.flush(EXISTING);
    await settle();
  });

  it('S17 the control-unit select is preselected for a stored UNIDAD and saves the canonical value', async () => {
    await render({ ...EXISTING, controlUnit: 'UNIDAD' });
    const select = root.querySelector<HTMLSelectElement>('#pf-control-unit')!;
    expect(select.value).toBe('Unidad');
    expect(select.selectedOptions[0]?.textContent?.trim()).toBe('Unidad');
    await save();
    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(req.request.body.controlUnit).toBe('Unidad');
    req.flush(EXISTING);
    await settle();
  });

  it('S17 an unknown stored unit is kept as an extra option and sent unchanged', async () => {
    await render({ ...EXISTING, controlUnit: 'Copa' });
    const select = root.querySelector<HTMLSelectElement>('#pf-control-unit')!;
    expect(Array.from(select.options).map((o) => o.value)).toContain('Copa');
    expect(select.value).toBe('Copa');
    await save();
    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(req.request.body.controlUnit).toBe('Copa');
    req.flush(EXISTING);
    await settle();
  });

  it('enforces the docs/02 max lengths at their boundaries (name 60, description 120, season 40)', async () => {
    await render(null, undefined, true);
    fillRequired();
    type('pf-name', 'n'.repeat(61));
    type('pf-desc', 'd'.repeat(121));
    toggle('season');
    type('pf-season', 's'.repeat(41));
    type('pf-until', '2099-01-06');
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('name')).toBe('Máximo 60 caracteres.');
    expect(errorText('description')).toBe('Máximo 120 caracteres.');
    expect(errorText('seasonName')).toBe('Máximo 40 caracteres.');

    type('pf-name', 'n'.repeat(60));
    type('pf-desc', 'd'.repeat(120));
    type('pf-season', 's'.repeat(40));
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body.name).toHaveLength(60);
    expect(req.request.body.description).toHaveLength(120);
    expect(req.request.body.seasonName).toHaveLength(40);
    req.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();
  });

  it('CA2 is invalid with a season name and no "disponible hasta" date', async () => {
    await render(null, undefined, true);
    fillRequired();
    toggle('season');
    type('pf-season', 'Navidad');
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('seasonUntil')).toBe(SEASON_UNTIL_REQUIRED);

    type('pf-until', '2099-01-06');
    await save();
    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body.seasonName).toBe('Navidad');
    expect(req.request.body.seasonUntil).toBe('2099-01-06');
    req.flush(EXISTING);
    await settle();
  });

  it('CA4 is invalid with a quantity and no expiry date', async () => {
    await render(null, undefined, true);
    fillRequired();
    toggle('lot');
    type('pf-qty', '10');
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('lotExpiresOn')).toBe(LOT_EXPIRY_REQUIRED);
  });

  it('CA4 is invalid with an expiry date before today (America/Bogota)', async () => {
    await render(null, undefined, true);
    fillRequired();
    toggle('lot');
    type('pf-qty', '10');
    type('pf-exp', dayFromToday(-1));
    await save();

    http.expectNone(PRODUCTS_URL);
    expect(errorText('lotExpiresOn')).toBe(LOT_EXPIRY_PAST);
  });

  it('CA4 sends initialLot with a quantity and an expiry date of today or later', async () => {
    await render(null, undefined, true);
    fillRequired();
    toggle('lot');
    type('pf-qty', '10');
    type('pf-exp', businessToday());
    await save();

    const req = http.expectOne(PRODUCTS_URL);
    expect(req.request.body.initialLot).toEqual({ quantity: 10, expiresOn: businessToday() });
    req.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();
  });

  it('HU-23 CA1 does not show the icon field and does not send icon when creating', async () => {
    await render();
    expect(root.querySelector('#pf-icon')).toBeNull();
    expect(root.textContent).not.toContain('Ícono');
    fillRequired();
    await save();
    const req = http.expectOne(PRODUCTS_URL);
    expect('icon' in req.request.body).toBe(false);
    req.flush(EXISTING, { status: 201, statusText: 'Created' });
    await settle();
  });

  it('HU-23 CA1 editing a product without icon does not invent one (no icon key)', async () => {
    await render({ ...EXISTING, icon: null });
    await save();
    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect('icon' in req.request.body).toBe(false);
    req.flush(EXISTING);
    await settle();
  });

  it('HU-23 CA2 Lote inicial and Temporada are collapsible sections, closed by default, without "(opcional)"', async () => {
    await render(null, undefined, true);
    const season = root.querySelector<HTMLButtonElement>('[data-testid="toggle-season"]')!;
    const lot = root.querySelector<HTMLButtonElement>('[data-testid="toggle-lot"]')!;
    expect(season.textContent).toContain('Temporada');
    expect(lot.textContent).toContain('Lote inicial');
    expect(root.textContent).not.toContain('(opcional)');
    expect(season.getAttribute('aria-expanded')).toBe('false');
    expect(lot.getAttribute('aria-expanded')).toBe('false');
    expect(root.querySelector<HTMLElement>('#pf-season-panel')!.hidden).toBe(true);
    expect(root.querySelector<HTMLElement>('#pf-lot-panel')!.hidden).toBe(true);
    expect(root.querySelector(`#${season.getAttribute('aria-controls')}`)).not.toBeNull();
    expect(root.querySelector(`#${lot.getAttribute('aria-controls')}`)).not.toBeNull();

    toggle('season');
    toggle('lot');
    expect(season.getAttribute('aria-expanded')).toBe('true');
    expect(root.querySelector<HTMLElement>('#pf-season-panel')!.hidden).toBe(false);
    expect(root.querySelector<HTMLElement>('#pf-lot-panel')!.hidden).toBe(false);
  });

  it('HU-23 CA2 a collapsed section with data shows it in the toggle title', async () => {
    await render(null, undefined, true);
    toggle('lot');
    type('pf-qty', '12');
    type('pf-exp', '2026-12-31');
    toggle('lot');
    toggle('season');
    type('pf-season', 'Navidad');
    type('pf-until', '2099-01-06');
    toggle('season');
    const text = (t: string) => root.querySelector(`[data-testid="toggle-${t}"]`)!.textContent!.replace(/\s+/g, ' ');
    expect(root.querySelector('[data-testid="toggle-lot"]')!.getAttribute('aria-expanded')).toBe('false');
    expect(text('lot')).toContain('Lote inicial · 12 u., vence 2026-12-31');
    expect(text('season')).toContain('Temporada · Navidad hasta 2099-01-06');
  });

  it('HU-23 CA1 editing a product WITH icon sends icon: product.icon in the PUT', async () => {
    await render(EXISTING);
    await save();
    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(req.request.body.icon).toBe(EXISTING.icon);
    req.flush(EXISTING);
    await settle();
  });

  it('HU-23 CA2 editing a product with a season opens the Temporada section', async () => {
    await render({ ...EXISTING, seasonName: 'Navidad', seasonUntil: '2099-12-31' }, undefined, true);
    expect(root.querySelector('[data-testid="toggle-season"]')!.getAttribute('aria-expanded')).toBe('true');
    expect(root.querySelector<HTMLInputElement>('#pf-season')!.value).toBe('Navidad');
  });

  it('HU-23 CA3 a server error on a collapsed section opens it so the error is visible', async () => {
    await render(null, undefined, true);
    fillRequired();
    await save();
    const req = http.expectOne(PRODUCTS_URL);
    req.flush(
      { status: 400, errors: [{ field: 'seasonUntil', message: SEASON_UNTIL_REQUIRED }] },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    await fixture.whenStable();
    expect(root.querySelector('[data-testid="toggle-season"]')!.getAttribute('aria-expanded')).toBe('true');
    expect(errorText('seasonUntil')).toBe(SEASON_UNTIL_REQUIRED);
  });

  it('CA3 editing preselects the product category in the list and lets the admin change it', async () => {
    await render(EXISTING);
    expect(root.querySelector<HTMLSelectElement>('#pf-category')!.value).toBe('2');

    pick('pf-category', '1');
    await save();

    const req = http.expectOne(`${PRODUCTS_URL}/7`);
    expect(req.request.body.categoryId).toBe(1);
    req.flush({ ...EXISTING, categoryId: 1, categoryName: 'Cervezas' });
    await settle();
    expect(saved.length).toBe(1);
  });

  it('CA3 a 422 for a category that no longer exists is shown as a toast', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
    await render();
    fillRequired();
    await save();

    http
      .expectOne(PRODUCTS_URL)
      .flush({ status: 422, detail: 'La categoría no existe.' }, { status: 422, statusText: 'Unprocessable Content' });
    await settle();
    await fixture.whenStable();

    expect(toast).toHaveBeenCalledWith('La categoría no existe.');
    expect(saved).toEqual([]);
  });

  it('S3 a product that controls stock shows a note and no recipe editor', async () => {
    await render({ ...EXISTING, tracksStock: true });
    expect(root.querySelector('[data-testid="recipe-editor"]')).toBeNull();
    expect(root.querySelector('[data-testid="recipe-stock-note"]')!.textContent).toContain('no controla existencias');
  });

  it('S3 a product that does not control stock shows the recipe editor', async () => {
    await render({ ...EXISTING, tracksStock: false });
    await flushRecipeEditor(7);
    expect(root.querySelector('[data-testid="recipe-editor"]')).not.toBeNull();
    expect(root.querySelector('[data-testid="recipe-stock-note"]')).toBeNull();
  });

  describe('P7 combo composition', () => {
    const RECIPE_LINE = { ingredientId: 3, ingredientName: 'Ron', unit: 'Ml', quantity: 60 };

    it('P7 a product without stock control that exists shows both the recipe and the combo editor', async () => {
      await render({ ...EXISTING, tracksStock: false });
      await flushRecipeEditor(7);
      expect(root.querySelector('[data-testid="recipe-editor"]')).not.toBeNull();
      expect(root.querySelector('[data-testid="combo-editor"]')).not.toBeNull();
      expect(root.querySelector('[data-testid="combo-disabled"]')).toBeNull();
      expect(root.querySelector('[data-testid="recipe-disabled"]')).toBeNull();
    });

    it('P7 a product that controls stock shows no combo editor', async () => {
      await render({ ...EXISTING, tracksStock: true });
      expect(root.querySelector('[data-testid="combo-editor"]')).toBeNull();
    });

    it('P7 creating a product without stock control shows a note instead of the combo editor', async () => {
      await render(null, undefined, true);
      root.querySelector<HTMLInputElement>('[data-testid="tracks-stock-check"]')!.click();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="combo-editor"]')).toBeNull();
      expect(root.querySelector('[data-testid="combo-create-note"]')).not.toBeNull();
    });

    it('P7 combo editor stays disabled until the saved product has tracksStock=false', async () => {
      await render({ ...EXISTING, tracksStock: true });
      root.querySelector<HTMLInputElement>('[data-testid="tracks-stock-check"]')!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      http.match((r) => r.url !== '').forEach((r) => {
        if (r.request.url.endsWith('/recipe')) r.flush({ productId: 7, lines: [] });
        else if (r.request.url.endsWith('/combo')) r.flush({ components: [], groups: [] });
        else r.flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
      });
      await settle();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="combo-disabled"]')!.textContent).toContain(
        'Guarda el producto sin control de existencias para configurar su composición.',
      );
      expect(root.querySelector('[data-testid="combo-save"]')).toBeNull();
    });

    it('P7 removing the composition (saving empty) enables the recipe editor again', async () => {
      await render({ ...EXISTING, tracksStock: false, comboConfigured: true });
      await flushRecipeEditor(7, [], { components: [{ productId: 3, productName: 'Tabla', quantity: 1 }], groups: [] });
      expect(root.querySelector('[data-testid="recipe-disabled"]')).not.toBeNull();
      root.querySelector<HTMLButtonElement>('[data-testid="combo-component-remove"]')!.click();
      fixture.detectChanges();
      root.querySelector<HTMLButtonElement>('[data-testid="combo-save"]')!.click();
      http.expectOne((r) => r.url === `${PRODUCTS_URL}/7/combo` && r.method === 'PUT').flush({ components: [], groups: [] });
      await settle();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="recipe-disabled"]')).toBeNull();
      expect(root.querySelector('[data-testid="recipe-save"]')).not.toBeNull();
    });

    it('P7 removing the recipe (saving empty) enables the combo editor again', async () => {
      await render({ ...EXISTING, tracksStock: false });
      await flushRecipeEditor(7, [RECIPE_LINE]);
      expect(root.querySelector('[data-testid="combo-disabled"]')).not.toBeNull();
      root.querySelector<HTMLButtonElement>('[data-testid="recipe-remove"]')!.click();
      fixture.detectChanges();
      root.querySelector<HTMLButtonElement>('[data-testid="recipe-save"]')!.click();
      http.expectOne((r) => r.url === `${PRODUCTS_URL}/7/recipe` && r.method === 'PUT').flush({ productId: 7, lines: [] });
      await settle();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="combo-disabled"]')).toBeNull();
      expect(root.querySelector('[data-testid="combo-save"]')).not.toBeNull();
    });

    it('P7 a product with its own recipe disables the combo editor with the exclusion message', async () => {
      await render({ ...EXISTING, tracksStock: false });
      await flushRecipeEditor(7, [RECIPE_LINE]);
      expect(root.querySelector('[data-testid="combo-disabled"]')!.textContent).toContain(
        'Este producto tiene receta propia; quítala para configurarlo como combo.',
      );
      expect(root.querySelector('[data-testid="combo-save"]')).toBeNull();
      expect(root.querySelector('[data-testid="recipe-disabled"]')).toBeNull();
    });

    it('P7 a configured combo (comboConfigured) disables the recipe editor with the exclusion message', async () => {
      await render({ ...EXISTING, tracksStock: false, comboConfigured: true });
      await flushRecipeEditor(7, [], {
        components: [{ productId: 3, productName: 'Tabla', quantity: 1 }],
        groups: [],
      });
      expect(root.querySelector('[data-testid="recipe-disabled"]')!.textContent).toContain(
        'Este producto es un combo con componentes; quita la composición para darle receta.',
      );
      expect(root.querySelector('[data-testid="recipe-save"]')).toBeNull();
      expect(root.querySelector('[data-testid="combo-disabled"]')).toBeNull();
    });
  });

  describe('P8 portions and shots', () => {
    function chooseMode(mode: string): void {
      const select = root.querySelector<HTMLSelectElement>('#pf-control-mode')!;
      select.value = mode;
      select.dispatchEvent(new Event('input'));
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    }

    it('P8 offers «Tipo de control» (Unidades, Porciones, Shots) only in Inventario with stock control', async () => {
      await render(null, undefined, true);
      const options = Array.from(root.querySelectorAll<HTMLOptionElement>('#pf-control-mode option')).map((o) =>
        o.textContent?.trim(),
      );
      expect(options).toEqual(['Unidades', 'Porciones', 'Shots']);
      expect(root.querySelector('#pf-control-unit')).not.toBeNull();
      expect(root.querySelector('[data-testid="portions-field"]')).toBeNull();

      await render(null, undefined, false);
      expect(root.querySelector('#pf-control-mode')).toBeNull();
    });

    it('P8 Porciones asks for «Porciones por presentación» (required, integer > 0), hides the manual unit and sends portionKind', async () => {
      await render(null, undefined, true);
      fillRequired();
      chooseMode('PORTION');
      expect(root.querySelector('#pf-control-unit')).toBeNull();
      expect(root.querySelector('label[for="pf-portions"]')!.textContent).toContain('Porciones por presentación');

      await save();
      expect(errorText('portionsPerPresentation')).toContain('porciones salen de cada presentación');
      http.expectNone(PRODUCTS_URL);

      type('pf-portions', '2.5');
      await save();
      expect(errorText('portionsPerPresentation')).not.toBe('');
      http.expectNone(PRODUCTS_URL);

      type('pf-portions', '32');
      type('pf-purchase-presentation', '500 gr');
      await save();
      const req = http.expectOne(PRODUCTS_URL);
      expect(req.request.body).toMatchObject({
        controlUnit: 'Porción',
        portionKind: 'PORTION',
        portionsPerPresentation: 32,
        purchasePresentation: '500 gr',
      });
      req.flush({ ...EXISTING, id: 9 }, { status: 201, statusText: 'Created' });
      await settle();
      expect(saved.length).toBe(1);
    });

    it('P8 Shots uses «Shots por presentación» and sends controlUnit «Shot»', async () => {
      await render(null, undefined, true);
      fillRequired();
      chooseMode('SHOT');
      expect(root.querySelector('label[for="pf-portions"]')!.textContent).toContain('Shots por presentación');
      type('pf-portions', '25');
      await save();
      const req = http.expectOne(PRODUCTS_URL);
      expect(req.request.body).toMatchObject({ controlUnit: 'Shot', portionKind: 'SHOT', portionsPerPresentation: 25 });
      req.flush({ ...EXISTING, id: 9 }, { status: 201, statusText: 'Created' });
      await settle();
    });

    it('P8 going back to Unidades clears the ratio and sends nulls', async () => {
      await render(null, undefined, true);
      fillRequired();
      chooseMode('PORTION');
      type('pf-portions', '4');
      chooseMode('UNIT');
      expect(root.querySelector('[data-testid="portions-field"]')).toBeNull();
      await save();
      const req = http.expectOne(PRODUCTS_URL);
      expect(req.request.body).toMatchObject({ controlUnit: 'Unidad', portionKind: null, portionsPerPresentation: null });
      req.flush({ ...EXISTING, id: 9 }, { status: 201, statusText: 'Created' });
      await settle();
    });

    it('P8 editing a product that already uses portions loads the kind and resends it', async () => {
      await render({ ...EXISTING, controlUnit: 'Porción', portionKind: 'PORTION', portionsPerPresentation: 32 }, undefined, true);
      expect((root.querySelector('#pf-control-mode') as HTMLSelectElement).value).toBe('PORTION');
      expect((root.querySelector('#pf-portions') as HTMLInputElement).value).toBe('32');
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body).toMatchObject({ portionKind: 'PORTION', portionsPerPresentation: 32, controlUnit: 'Porción' });
      req.flush({ ...EXISTING });
      await settle();
    });

    it('P8 a 422 from the backend is shown inside the form, which stays usable', async () => {
      const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
      await render({ ...EXISTING, tracksStock: true }, undefined, true);
      chooseMode('PORTION');
      type('pf-portions', '10');
      await save();
      const message = 'No se puede cambiar el tipo de control: el producto tiene existencias o movimientos.';
      http
        .expectOne(`${PRODUCTS_URL}/7`)
        .flush({ status: 422, detail: message }, { status: 422, statusText: 'Unprocessable Content' });
      await settle();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(root.querySelector('[data-testid="server-error"]')!.textContent).toContain(message);
      expect(toast).toHaveBeenCalledWith(message);
      expect(saved).toEqual([]);
      const button = root.querySelector<HTMLButtonElement>('[data-testid="save-product"]')!;
      expect(button.disabled).toBe(false);
      expect((root.querySelector('#pf-portions') as HTMLInputElement).value).toBe('10');
    });
  });

  describe('requiresRecipe (marca «Requiere receta»)', () => {
    const check = () => root.querySelector<HTMLInputElement>('[data-testid="requires-recipe-check"]');
    const tracksStock = () => root.querySelector<HTMLInputElement>('[data-testid="tracks-stock-check"]')!;

    it('S2 the checkbox is shown only when the product does not track stock and is not a combo', async () => {
      await render({ ...EXISTING, tracksStock: false });
      await flushRecipeEditor(7);
      expect(check()).not.toBeNull();
      expect(root.textContent).toContain(
        'Si está marcada, el producto no se puede vender mientras no tenga una receta configurada.',
      );
      expect(root.textContent).toContain('Requiere receta (preparación)');
    });

    it('S2 the checkbox is hidden while the product tracks stock', async () => {
      await render({ ...EXISTING, tracksStock: true });
      expect(check()).toBeNull();
    });

    it('S2 the checkbox is hidden for a combo (isCombo)', async () => {
      await render({ ...EXISTING, tracksStock: false, isCombo: true });
      await flushRecipeEditor(7);
      expect(check()).toBeNull();
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body.requiresRecipe).toBe(false);
      req.flush({ ...EXISTING, tracksStock: false });
      await settle();
    });

    it('S2 the checkbox is hidden for a combo (comboConfigured)', async () => {
      await render({ ...EXISTING, tracksStock: false, comboConfigured: true });
      await flushRecipeEditor(7, [], {
        components: [{ productId: 3, productName: 'Tabla', quantity: 1 }],
        groups: [],
      });
      expect(check()).toBeNull();
    });

    it('S2 creating: unchecked by default and the POST carries requiresRecipe=false; checking it sends true', async () => {
      await render();
      expect(check()).toBeNull(); // tracksStock=true por defecto
      fillRequired();
      tracksStock().click();
      fixture.detectChanges();
      expect(check()!.checked).toBe(false);
      await save();
      let req = http.expectOne(PRODUCTS_URL);
      expect(req.request.body.requiresRecipe).toBe(false);
      req.flush({ ...EXISTING, id: 9, tracksStock: false }, { status: 201, statusText: 'Created' });
      await settle();

      fixture.destroy();
      await render();
      fillRequired();
      tracksStock().click();
      fixture.detectChanges();
      check()!.click();
      fixture.detectChanges();
      await save();
      req = http.expectOne(PRODUCTS_URL);
      expect(req.request.body).toMatchObject({ tracksStock: false, requiresRecipe: true });
      req.flush({ ...EXISTING, id: 9, tracksStock: false, requiresRecipe: true }, { status: 201, statusText: 'Created' });
      await settle();
    });

    it('S2 editing: loads the product value and resends it', async () => {
      await render({ ...EXISTING, tracksStock: false, requiresRecipe: true });
      await flushRecipeEditor(7);
      expect(check()!.checked).toBe(true);
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body.requiresRecipe).toBe(true);
      req.flush({ ...EXISTING, tracksStock: false, requiresRecipe: true });
      await settle();
    });

    it('S2 editing: turning stock control on unchecks the mark and sends requiresRecipe=false', async () => {
      await render({ ...EXISTING, tracksStock: false, requiresRecipe: true });
      await flushRecipeEditor(7);
      tracksStock().click();
      fixture.detectChanges();
      expect(check()).toBeNull();
      tracksStock().click();
      fixture.detectChanges();
      await flushRecipeEditor(7); // the editors are created again
      expect(check()!.checked).toBe(false);
      tracksStock().click();
      fixture.detectChanges();
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body).toMatchObject({ tracksStock: true, requiresRecipe: false });
      req.flush({ ...EXISTING, tracksStock: true });
      await settle();
    });

    it('S2 it is never checked automatically (name, category or an existing recipe)', async () => {
      await render({ ...EXISTING, name: 'Hamburguesa', categoryName: 'Comidas', tracksStock: false });
      await flushRecipeEditor(7, [{ ingredientId: 3, ingredientName: 'Pan', unit: 'Unidad', quantity: 1 }]);
      expect(check()!.checked).toBe(false);
      await save();
      const req = http.expectOne(`${PRODUCTS_URL}/7`);
      expect(req.request.body.requiresRecipe).toBe(false);
      req.flush({ ...EXISTING, tracksStock: false });
      await settle();
    });

    it('S3 the recipe editor receives the mark and shows the «requires recipe» notice', async () => {
      await render({ ...EXISTING, tracksStock: false, requiresRecipe: true });
      await flushRecipeEditor(7);
      expect(root.querySelector('[data-testid="recipe-empty-required"]')!.textContent).toContain(
        'Sin receta: este producto requiere receta y no se podrá vender hasta que la configures.',
      );
    });
  });
});
