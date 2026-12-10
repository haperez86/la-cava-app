import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { Page } from '../../shared/http/page';
import { MENU_PAGE_SIZE, MenuPage } from './menu-page';
import { Product } from './product.model';
import { CATEGORIES_URL, PRODUCTS_URL } from './products.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const MALBEC: Product = {
  id: 1,
  name: 'Copa de Malbec',
  categoryId: 2,
  categoryName: 'Vinos',
  price: 22000,
  controlUnit: 'Botella',
  purchasePresentation: 'Caja de 6',
  purchaseCost: 12000,
  supplier: 'Distribuidora local',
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

const PONCHE: Product = {
  ...MALBEC,
  id: 2,
  name: 'Ponche navideño',
  categoryName: 'Cócteles',
  price: 18500,
  active: false,
  seasonName: 'Navidad',
  seasonUntil: '2026-12-31',
  available: 0,
  state: 'INACTIVE',
  orderable: false,
  blockReason: 'Retirado de la carta',
};

function page(content: Product[], totalElements = content.length): Page<Product> {
  return { content, page: 0, size: MENU_PAGE_SIZE, totalElements, totalPages: Math.ceil(totalElements / MENU_PAGE_SIZE) };
}

describe('MenuPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<MenuPage>;
  let root: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MenuPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function expectList(): TestRequest {
    return http.expectOne((r) => r.url === PRODUCTS_URL && r.method === 'GET');
  }

  async function flushAndRender(): Promise<void> {
    await settle();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function render(products: Product[] = [MALBEC, PONCHE]): Promise<void> {
    fixture = TestBed.createComponent(MenuPage);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    expectList().flush(page(products));
    http.expectOne(CATEGORIES_URL).flush([
      { id: 1, name: 'Cócteles', description: 'Bebidas', active: true },
      { id: 2, name: 'Vinos', description: 'Vinos de la casa', active: true },
    ]);
    await flushAndRender();
  }

  function cards(): HTMLElement[] {
    return Array.from(root.querySelectorAll<HTMLElement>('[data-testid="product"]'));
  }

  it('lists products with icon, category, COP price without decimals, stock, season and state pill', async () => {
    fixture = TestBed.createComponent(MenuPage);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    const req = expectList();
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe(String(MENU_PAGE_SIZE));
    expect(req.request.params.get('sellable')).toBe('true'); // D80: el Menú solo lista lo vendible
    expect(req.request.params.get('sort')).toBe('name,asc');
    expect(req.request.params.has('q')).toBe(false);
    req.flush(page([MALBEC, PONCHE]));
    http.expectOne(CATEGORIES_URL).flush([]);
    await flushAndRender();

    const [malbec, ponche] = cards();
    expect(malbec.textContent).toContain('🍷');
    expect(malbec.textContent).toContain('Vinos');
    expect(malbec.textContent).toContain('$ 22.000');
    expect(malbec.querySelector('[data-testid="product-available"]')?.textContent).toContain('18 disponible(s)');
    expect(malbec.querySelector('[data-testid="product-inventory-details"]')?.textContent).toContain('Unidad: Botella');
    // S17: el Menú no muestra el stock mínimo en tarjetas ni detalles.
    expect(malbec.textContent).not.toContain('Stock mínimo');
    expect(malbec.querySelector('[data-testid="product-purchase-cost"]')?.textContent).toContain('$ 12.000');
    expect(malbec.querySelector('[data-testid="product-presentation"]')?.textContent).toContain('Caja de 6');
    expect(malbec.querySelector('[data-testid="product-supplier"]')?.textContent).toContain('Distribuidora local');
    expect(malbec.querySelector('[data-testid="product-state"]')?.textContent?.trim()).toBe('En la carta');
    expect(malbec.querySelector('[data-testid="product-season"]')).toBeNull();
    expect(ponche.querySelector('[data-testid="product-season"]')?.textContent).toContain('Navidad · hasta 31/12/2026');
    expect(ponche.querySelector('[data-testid="product-season"] svg')).not.toBeNull();
    expect(ponche.querySelector('[data-testid="product-season"]')?.textContent).not.toContain('🗓');
    expect(ponche.querySelector('[data-testid="product-state"]')?.textContent?.trim()).toBe('Retirado de la carta');
    expect(root.querySelector('[data-testid="pagination-summary"]')?.textContent).toContain('Mostrando 1–2 de 2');
  });

  it('D82 a product that does not control stock is "En la carta" without «Agotado» or stock count', async () => {
    await render([
      { ...MALBEC, id: 12, name: 'Combo sin stock', tracksStock: false, available: 0, state: 'ON_MENU', orderable: true },
    ]);

    const [combo] = cards();
    expect(combo.querySelector('[data-testid="product-state"]')?.textContent?.trim()).toBe('En la carta');
    expect(combo.querySelector('[data-testid="product-available"]')).toBeNull();
    expect(combo.textContent).not.toContain('Agotado');
    expect(combo.textContent).not.toContain('disponible(s)');
  });

  it('searches by text and filters by category from the first page', async () => {
    await render();

    const search = root.querySelector<HTMLInputElement>('#menu-search')!;
    search.value = 'malbec';
    search.dispatchEvent(new Event('input'));
    const byText = expectList();
    expect(byText.request.params.get('q')).toBe('malbec');
    expect(byText.request.params.get('page')).toBe('0');
    byText.flush(page([MALBEC]));
    await flushAndRender();
    expect(cards().length).toBe(1);

    const select = root.querySelector<HTMLSelectElement>('#menu-category')!;
    select.value = '2';
    select.dispatchEvent(new Event('change'));
    const byCategory = expectList();
    expect(byCategory.request.params.get('categoryId')).toBe('2');
    expect(byCategory.request.params.get('q')).toBe('malbec');
    byCategory.flush(page([MALBEC]));
    await flushAndRender();
  });

  it('requests the next page from the paginator', async () => {
    fixture = TestBed.createComponent(MenuPage);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    expectList().flush(page([MALBEC], 30));
    http.expectOne(CATEGORIES_URL).flush([]);
    await flushAndRender();

    root.querySelector<HTMLButtonElement>('[data-testid="pagination-next"]')!.click();
    const next = expectList();
    expect(next.request.params.get('page')).toBe('1');
    next.flush({ ...page([PONCHE], 30), page: 1 });
    await flushAndRender();
  });

  it('CA3 "Retirar de la carta" calls PATCH {active:false}, updates the card and confirms with a toast', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
    await render();
    const toggle = cards()[0].querySelector<HTMLButtonElement>('[data-testid="toggle-active"]')!;
    expect(toggle.textContent?.trim()).toBe('Retirar de la carta');

    toggle.click();
    const req = http.expectOne(`${PRODUCTS_URL}/1/active`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ active: false });
    req.flush({ ...MALBEC, active: false });
    await settle();
    expectList().flush(page([{ ...MALBEC, active: false, state: 'INACTIVE', orderable: false, blockReason: 'Retirado de la carta' }, PONCHE]));
    await flushAndRender();

    expect(cards()[0].querySelector('[data-testid="product-state"]')?.textContent?.trim()).toBe('Retirado de la carta');
    expect(cards()[0].querySelector('[data-testid="toggle-active"]')?.textContent?.trim()).toBe('Volver a la carta');
    expect(toast).toHaveBeenCalledWith('«Copa de Malbec» se retiró de la carta.');
  });

  it('CA3 "Volver a la carta" calls PATCH {active:true} and marks the product active', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
    await render();

    cards()[1].querySelector<HTMLButtonElement>('[data-testid="toggle-active"]')!.click();
    const req = http.expectOne(`${PRODUCTS_URL}/2/active`);
    expect(req.request.body).toEqual({ active: true });
    req.flush({ ...PONCHE, active: true });
    await settle();
    expectList().flush(page([MALBEC, { ...PONCHE, active: true, state: 'OUT_OF_STOCK', blockReason: 'Agotado' }]));
    await flushAndRender();

    expect(cards()[1].querySelector('[data-testid="product-state"]')?.textContent?.trim()).toBe('Agotado');
    expect(toast).toHaveBeenCalledWith('«Ponche navideño» volvió a la carta.');
  });

  it('CA3 keeps the state and shows a toast when the PATCH fails', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
    await render();

    cards()[0].querySelector<HTMLButtonElement>('[data-testid="toggle-active"]')!.click();
    http
      .expectOne(`${PRODUCTS_URL}/1/active`)
      .flush({ status: 403, detail: 'No tienes permiso.' }, { status: 403, statusText: 'Forbidden' });
    await flushAndRender();

    expect(cards()[0].querySelector('[data-testid="product-state"]')?.textContent?.trim()).toBe('En la carta');
    expect(toast).toHaveBeenCalledWith('No tienes permiso.');
  });

  it('"Nuevo producto" opens the create form; after saving it closes, confirms and reloads list and categories', async () => {
    const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
    await render();

    root.querySelector<HTMLButtonElement>('[data-testid="new-product"]')!.click();
    await flushAndRender();
    expect(root.querySelector('#product-modal-title')?.textContent).toContain('Nuevo producto');
    expect(root.querySelector('[data-testid="initial-lot"]')).toBeNull();

    const set = (id: string, value: string) => {
      const input = root.querySelector<HTMLInputElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    };
    set('pf-name', 'Tabla mixta');
    const select = root.querySelector<HTMLSelectElement>('#pf-category')!;
    select.value = '1';
    select.dispatchEvent(new Event('input'));
    set('pf-price', '45000');
    root.querySelector<HTMLButtonElement>('[data-testid="save-product"]')!.click();
    await settle();
    http.expectOne((r) => r.url === PRODUCTS_URL && r.method === 'POST').flush({ ...MALBEC, id: 3, name: 'Tabla mixta' });
    await settle();

    expectList().flush(page([MALBEC, PONCHE]));
    http.expectOne(CATEGORIES_URL).flush([]);
    await flushAndRender();
    expect(root.querySelector('[role="dialog"]')).toBeNull();
    expect(toast).toHaveBeenCalledWith('Producto «Tabla mixta» creado.');
  });

  it('"Editar" opens the edit form prefilled and without the initial lot', async () => {
    await render();

    cards()[0].querySelector<HTMLButtonElement>('[data-testid="edit-product"]')!.click();
    await flushAndRender();

    expect(root.querySelector('#product-modal-title')?.textContent).toContain('Editar producto');
    expect(root.querySelector<HTMLInputElement>('#pf-name')!.value).toBe('Copa de Malbec');
    expect(root.querySelector('[data-testid="initial-lot"]')).toBeNull();

    root.querySelector<HTMLButtonElement>('.close')!.click();
    await flushAndRender();
    expect(root.querySelector('[role="dialog"]')).toBeNull();
  });

  it('CA1 each card shows the pill for its state: En la carta, Retirado de la carta, Fuera de temporada, Agotado', async () => {
    await render([
      MALBEC,
      PONCHE,
      { ...MALBEC, id: 3, name: 'Sangría', state: 'OUT_OF_SEASON', orderable: false, blockReason: 'Fuera de temporada' },
      { ...MALBEC, id: 4, name: 'Cerveza', available: 0, state: 'OUT_OF_STOCK', orderable: false, blockReason: 'Agotado' },
    ]);
    const pills = cards().map((c) => c.querySelector('[data-testid="product-state"]')!);
    expect(pills.map((p) => p.textContent?.trim())).toEqual([
      'En la carta',
      'Retirado de la carta',
      'Fuera de temporada',
      'Agotado',
    ]);
    expect(pills[0].classList.contains('danger')).toBe(false);
    pills.slice(1).forEach((p) => expect(p.classList.contains('danger')).toBe(true));
  });

  it('CA2 each state option sends its `state` value from page 0 and "Todos" sends none', async () => {
    await render();
    const select = root.querySelector<HTMLSelectElement>('#menu-state')!;
    expect(Array.from(select.options).map((o) => o.textContent?.trim())).toEqual([
      'Todos',
      'En la carta',
      'Agotados',
      'De temporada',
      'Fuera de temporada',
      'Inactivos',
    ]);
    for (const value of ['ON_MENU', 'OUT_OF_STOCK', 'SEASONAL', 'OUT_OF_SEASON', 'INACTIVE']) {
      select.value = value;
      select.dispatchEvent(new Event('change'));
      const req = expectList();
      expect(req.request.params.get('state')).toBe(value);
      expect(req.request.params.get('page')).toBe('0');
      req.flush(page([MALBEC]));
      await flushAndRender();
    }
    select.value = '';
    select.dispatchEvent(new Event('change'));
    const all = expectList();
    expect(all.request.params.has('state')).toBe(false);
    all.flush(page([MALBEC]));
    await flushAndRender();
  });

  it('CA2 changing the state filter returns to page 0 and combines with q and category', async () => {
    fixture = TestBed.createComponent(MenuPage);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    expectList().flush(page([MALBEC], 30));
    http.expectOne(CATEGORIES_URL).flush([{ id: 2, name: 'Vinos' }]);
    await flushAndRender();

    const search = root.querySelector<HTMLInputElement>('#menu-search')!;
    search.value = 'mal';
    search.dispatchEvent(new Event('input'));
    expectList().flush(page([MALBEC], 30));
    await flushAndRender();
    const category = root.querySelector<HTMLSelectElement>('#menu-category')!;
    category.value = '2';
    category.dispatchEvent(new Event('change'));
    expectList().flush(page([MALBEC], 30));
    await flushAndRender();

    root.querySelector<HTMLButtonElement>('[data-testid="pagination-next"]')!.click();
    expectList().flush({ ...page([MALBEC], 30), page: 1 });
    await flushAndRender();

    const select = root.querySelector<HTMLSelectElement>('#menu-state')!;
    select.value = 'OUT_OF_STOCK';
    select.dispatchEvent(new Event('change'));
    const req = expectList();
    expect(req.request.params.get('state')).toBe('OUT_OF_STOCK');
    expect(req.request.params.get('q')).toBe('mal');
    expect(req.request.params.get('categoryId')).toBe('2');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(page([]));
    await flushAndRender();
  });

  describe('Categorías dialog (LCV-HU-22)', () => {
    const CATEGORY_URL = (id: number) => `${CATEGORIES_URL}/${id}`;

    async function openDialog(): Promise<void> {
      await render();
      root.querySelector<HTMLButtonElement>('[data-testid="open-categories"]')!.click();
      fixture.detectChanges();
      await flushCategoryCounts({ 1: 3, 2: 2 });
      await flushAndRender();
    }

    async function flushCategoryCounts(counts: Readonly<Record<number, number>>): Promise<void> {
      await settle();
      const requests = http.match((r) => r.url === PRODUCTS_URL && r.params.has('categoryId'));
      expect(requests.map((r) => Number(r.request.params.get('categoryId'))).sort()).toEqual(
        Object.keys(counts).map(Number).sort(),
      );
      for (const request of requests) {
        const categoryId = Number(request.request.params.get('categoryId'));
        expect(request.request.params.get('size')).toBe('1');
        request.flush(page([], counts[categoryId]));
      }
      await settle();
      await fixture.whenStable();
    }

    function typeIn(selector: string, value: string): void {
      const input = root.querySelector<HTMLInputElement>(selector)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }

    function click(testId: string, index = 0): void {
      root.querySelectorAll<HTMLButtonElement>(`[data-testid="${testId}"]`)[index].click();
    }

    /** Tras un cambio el padre recarga las categorías y luego los productos. */
    async function flushReload(categories: { id: number; name: string; description?: string | null; active?: boolean }[]): Promise<void> {
      http.expectOne(CATEGORIES_URL).flush(categories);
      await settle();
      fixture.detectChanges();
      await flushCategoryCounts(Object.fromEntries(categories.map((category, index) => [category.id, index === 0 ? 3 : 2])));
      expectList().flush(page([MALBEC, PONCHE]));
      await flushAndRender();
    }

    it('CA1 "Categorías" opens a dialog listing the existing categories and it can be closed', async () => {
      await openDialog();

      expect(root.querySelector('#category-modal-title')?.textContent).toContain('Categorías');
      const names = Array.from(root.querySelectorAll('[data-testid="category-name"]')).map((n) => n.textContent?.trim());
      expect(names).toEqual(['Cócteles', 'Vinos']);

      click('close-categories');
      await flushAndRender();
      expect(root.querySelector('[role="dialog"]')).toBeNull();
    });

    it('shows category description and active state and provides fields to manage both', async () => {
      await openDialog();

      expect(root.textContent).toContain('Bebidas');
      expect(root.querySelector('[data-testid="category-active"]')).not.toBeNull();
      expect(root.querySelector('[data-testid="category-count"]')?.textContent).toContain('3 productos asociados');
      expect(root.querySelector('#cat-new-description')).not.toBeNull();
      click('edit-category', 0);
      await flushAndRender();
      expect(root.querySelector('#cat-edit-description')).not.toBeNull();
      expect(root.querySelector('#cat-edit-active')).not.toBeNull();
    });

    it('CA1 creates a category with POST, trims the name and refreshes categories and products', async () => {
      const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
      await openDialog();

      typeIn('#cat-new', '  Tablas  ');
      click('add-category');
      await settle();
      const req = http.expectOne((r) => r.url === CATEGORIES_URL && r.method === 'POST');
      expect(req.request.body).toEqual({ name: 'Tablas', description: '', active: true });
      req.flush({ id: 3, name: 'Tablas' }, { status: 201, statusText: 'Created' });
      await settle();
      await flushReload([
        { id: 1, name: 'Cócteles' },
        { id: 3, name: 'Tablas' },
        { id: 2, name: 'Vinos' },
      ]);

      expect(toast).toHaveBeenCalledWith('Categoría «Tablas» creada.');
      expect(root.querySelectorAll('[data-testid="category-row"]').length).toBe(3);
      expect(root.querySelector<HTMLInputElement>('#cat-new')!.value).toBe('');
    });

    it('saves a category description and defaults a new category to active', async () => {
      await openDialog();
      typeIn('#cat-new', 'Charcutería');
      typeIn('#cat-new-description', 'Embutidos y quesos curados');
      click('add-category');
      await settle();
      const request = http.expectOne((r) => r.url === CATEGORIES_URL && r.method === 'POST');
      expect(request.request.body).toEqual({ name: 'Charcutería', description: 'Embutidos y quesos curados', active: true });
      request.flush({ id: 3, name: 'Charcutería', description: 'Embutidos y quesos curados', active: true });
      await settle();
      await flushReload([
        { id: 1, name: 'Cócteles', description: 'Bebidas', active: true },
        { id: 2, name: 'Vinos', description: 'Vinos de la casa', active: true },
        { id: 3, name: 'Charcutería', description: 'Embutidos y quesos curados', active: true },
      ]);
      expect(root.textContent).toContain('Embutidos y quesos curados');
    });

    it('CA1 the name is required and limited to 40 characters: no request is sent', async () => {
      await openDialog();

      click('add-category');
      await settle();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="error-new-category"]')?.textContent?.trim()).toBe(
        'Ingresa el nombre de la categoría.',
      );

      typeIn('#cat-new', 'c'.repeat(41));
      click('add-category');
      await settle();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(root.querySelector('[data-testid="error-new-category"]')?.textContent?.trim()).toBe('Máximo 40 caracteres.');
      http.expectNone((r) => r.url === CATEGORIES_URL && r.method === 'POST');
    });

    it('CA1 a duplicate name (409) is shown under the field', async () => {
      await openDialog();

      typeIn('#cat-new', 'vinos');
      click('add-category');
      await settle();
      http
        .expectOne((r) => r.url === CATEGORIES_URL && r.method === 'POST')
        .flush({ status: 409, detail: 'Ya existe una categoría con ese nombre.' }, { status: 409, statusText: 'Conflict' });
      await settle();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(root.querySelector('[data-testid="error-new-category"]')?.textContent?.trim()).toBe(
        'Ya existe una categoría con ese nombre.',
      );
    });

    it('CA1 renames a category with PUT and refreshes', async () => {
      const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
      await openDialog();

      click('edit-category', 0);
      await flushAndRender();
      expect(root.querySelector<HTMLInputElement>('#cat-edit')!.value).toBe('Cócteles');
      expect(root.querySelector<HTMLInputElement>('#cat-edit-description')!.value).toBe('Bebidas');
      typeIn('#cat-edit', 'Coctelería');
      click('save-category');
      await settle();
      const req = http.expectOne((r) => r.url === CATEGORY_URL(1) && r.method === 'PUT');
      expect(req.request.body).toEqual({ name: 'Coctelería', description: 'Bebidas', active: true });
      req.flush({ id: 1, name: 'Coctelería', description: 'Bebidas', active: true });
      await settle();
      await flushReload([
        { id: 1, name: 'Coctelería' },
        { id: 2, name: 'Vinos' },
      ]);

      expect(toast).toHaveBeenCalledWith('Categoría «Coctelería» actualizada.');
      expect(root.querySelector('#cat-edit')).toBeNull();
      expect(root.querySelector('[data-testid="category-name"]')?.textContent?.trim()).toBe('Coctelería');
    });

    it('deactivates a category with its description preserved', async () => {
      const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
      await openDialog();
      click('toggle-category-active', 0);
      await settle();
      const request = http.expectOne((r) => r.url === CATEGORY_URL(1) && r.method === 'PUT');
      expect(request.request.body).toEqual({ name: 'Cócteles', description: 'Bebidas', active: false });
      request.flush({ id: 1, name: 'Cócteles', description: 'Bebidas', active: false });
      await settle();
      await flushReload([
        { id: 1, name: 'Cócteles', description: 'Bebidas', active: false },
        { id: 2, name: 'Vinos', description: 'Vinos de la casa', active: true },
      ]);
      expect(root.querySelector('[data-testid="category-active"]')?.textContent?.trim()).toBe('Inactiva');
      expect(toast).toHaveBeenCalledWith('Categoría «Cócteles» desactivada.');
    });

    it('CA1 deleting asks for confirmation first; cancelling sends nothing', async () => {
      await openDialog();

      click('delete-category', 1);
      await flushAndRender();
      expect(root.querySelector('[role="alertdialog"]')?.textContent).toContain('«Vinos»');
      click('confirm-cancel');
      await flushAndRender();

      expect(root.querySelector('[role="alertdialog"]')).toBeNull();
      http.expectNone((r) => r.method === 'DELETE');
    });

    it('CA1 confirming the deletion sends DELETE and refreshes', async () => {
      const toast = vi.spyOn(TestBed.inject(ToastService), 'success');
      await openDialog();

      click('delete-category', 0);
      await flushAndRender();
      click('confirm-accept');
      await settle();
      http
        .expectOne((r) => r.url === CATEGORY_URL(1) && r.method === 'DELETE')
        .flush(null, { status: 204, statusText: 'No Content' });
      await settle();
      await flushReload([{ id: 2, name: 'Vinos' }]);

      expect(toast).toHaveBeenCalledWith('Categoría «Cócteles» eliminada.');
      expect(root.querySelectorAll('[data-testid="category-row"]').length).toBe(1);
    });

    it('CA2 deleting a category with products (409) shows the server message as a toast, never alert()', async () => {
      const alertSpy = vi.spyOn(window, 'alert').mockImplementation(() => undefined);
      const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
      await openDialog();

      click('delete-category', 1);
      await flushAndRender();
      click('confirm-accept');
      await settle();
      const message = 'No se puede eliminar la categoría porque tiene productos asociados.';
      http
        .expectOne((r) => r.url === CATEGORY_URL(2) && r.method === 'DELETE')
        .flush({ status: 409, detail: message }, { status: 409, statusText: 'Conflict' });
      await settle();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(toast).toHaveBeenCalledWith(message);
      expect(alertSpy).not.toHaveBeenCalled();
      expect(root.querySelector('[role="alertdialog"]')).toBeNull();
      expect(root.querySelectorAll('[data-testid="category-row"]').length).toBe(2);
    });
  });

  describe('Inventory mode (S11)', () => {
    async function renderInventory(
      initialStock: 'AVAILABLE' | 'LOW' | 'OUT' | null = null,
      products: Product[] = [MALBEC, PONCHE],
    ): Promise<Product[]> {
      fixture = TestBed.createComponent(MenuPage);
      fixture.componentRef.setInput('inventoryMode', true);
      fixture.componentRef.setInput('initialStockState', initialStock);
      root = fixture.nativeElement as HTMLElement;
      fixture.detectChanges();
      for (const request of http.match((r) => r.url === PRODUCTS_URL)) {
        request.flush(page(request.request.params.get('size') === '1' ? [] : products));
      }
      http.match((r) => r.url === CATEGORIES_URL).forEach((r) => r.flush([]));
      http.match((r) => r.url === '/api/v1/inventory/summary').forEach((r) =>
        r.flush({ outOfStock: 0, lowStock: 0, expiring: 0, expiredUnits: 0, seasons: [] }),
      );
      await flushAndRender();
      return products;
    }

    it('S11 the Movimiento action of a row emits that product', async () => {
      const emitted: Product[] = [];
      await renderInventory();
      fixture.componentInstance.inventoryMovementRequested.subscribe((p) => emitted.push(p));
      root.querySelector<HTMLButtonElement>('[data-testid="movement-product"]')!.click();
      expect(emitted.map((p) => p.id)).toEqual([MALBEC.id]);
    });

    it('S17 without a configured minimum the row shows «Sin mínimo» and never a LOW state, even with little stock', async () => {
      await renderInventory(null, [{ ...MALBEC, minStock: 0, available: 1, controlUnit: 'UNIDAD' }]);
      const row = root.querySelector('[data-testid="inventory-product-row"]')!;
      expect(row.querySelector('[data-label="Stock mínimo"]')?.textContent?.trim()).toBe('Sin mínimo');
      expect(row.querySelector('[data-label="Estado"]')?.textContent?.trim()).toBe('Disponible');
      expect(row.querySelector('[data-label="Estado"] .pill.busy')).toBeNull();
      expect(row.querySelector('[data-label="Unidad"]')?.textContent?.trim()).toBe('Unidad');
    });

    it('P8 a portion product shows the four distinct magnitudes in the table, without costs per portion', async () => {
      await renderInventory(null, [
        {
          ...MALBEC,
          controlUnit: 'Porción',
          purchasePresentation: '500 gr',
          portionKind: 'PORTION',
          portionsPerPresentation: 32,
          available: 70,
        },
      ]);
      const cell = root.querySelector('[data-testid="inventory-product-row"] [data-label="Existencia"]')!;
      const clean = (id: string) => cell.querySelector(`[data-testid="${id}"]`)?.textContent?.replace(/\s+/g, ' ').trim();
      expect(clean('figure-presentation')).toBe('500 gr');
      expect(clean('figure-ratio')).toBe('32');
      expect(clean('figure-presentations')).toBe('2 + 6 sueltas');
      expect(clean('figure-available')).toBe('70');
      expect(cell.textContent?.toLowerCase()).not.toMatch(/costo|\$/);
      expect(root.querySelectorAll('th').length).toBe(9);
    });

    it('P8 a product without portions keeps its row without portion figures', async () => {
      await renderInventory(null, [{ ...MALBEC, portionKind: null, portionsPerPresentation: null }]);
      expect(root.querySelector('[data-testid="portion-figures"]')).toBeNull();
    });

    it('S17 with a minimum configured a product at or under it is LOW', async () => {
      await renderInventory(null, [{ ...MALBEC, minStock: 6, available: 6 }]);
      const row = root.querySelector('[data-testid="inventory-product-row"]')!;
      expect(row.querySelector('[data-label="Estado"]')?.textContent?.trim()).toBe('Stock bajo');
    });

    it('S17 the product editor opened from Inventario shows the optional minimum field', async () => {
      await renderInventory();
      root.querySelector<HTMLButtonElement>('[data-testid="edit-product"]')!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(root.querySelector('#pf-min')).not.toBeNull();
    });

    it('S11 shows the demo columns, with Lugar de compra and without a season filter', async () => {
      await renderInventory();
      const headers = Array.from(root.querySelectorAll('[data-testid="product-inventory-table"] th')).map((h) => h.textContent?.trim());
      expect(headers).toEqual([
        'Producto', 'Categoría', 'Unidad', 'Existencia', 'Stock mínimo', 'Costo de compra', 'Lugar de compra', 'Estado', 'Acciones',
      ]);
      expect(root.textContent).not.toContain('Temporada');
    });

    it('S11 an initial stock state filters from the start and asks for a wide page so no product is lost', async () => {
      fixture = TestBed.createComponent(MenuPage);
      fixture.componentRef.setInput('inventoryMode', true);
      fixture.componentRef.setInput('initialStockState', 'OUT');
      root = fixture.nativeElement as HTMLElement;
      fixture.detectChanges();
      const lists = http.match((r) => r.url === PRODUCTS_URL);
      expect(lists.some((r) => r.request.params.get('size') === '100')).toBe(true);
      lists.forEach((r) => r.flush(page([])));
      http.match((r) => r.url === CATEGORIES_URL).forEach((r) => r.flush([]));
      http.match((r) => r.url === '/api/v1/inventory/summary').forEach((r) =>
        r.flush({ outOfStock: 0, lowStock: 0, expiring: 0, expiredUnits: 0, seasons: [] }),
      );
      await flushAndRender();
      expect(root.querySelector<HTMLSelectElement>('#inventory-stock-state')!.value).toBe('OUT');
    });
  });
});
