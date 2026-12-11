import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ToastService } from '../../core/notifications/toast.service';
import {
  COMBO_GROUP_NAME_DUPLICATED,
  COMBO_GROUP_NAME_REQUIRED,
  COMBO_GROUP_OPTIONS_REQUIRED,
  COMBO_QUANTITY_INVALID,
  ComboEditor,
  isComboMemberCandidate,
} from './combo-editor';
import { comboUrl } from './combo.service';
import { Product } from './product.model';
import { PRODUCTS_URL } from './products.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const CATALOG = [
  { id: 3, name: 'Tabla de quesos', sellable: true },
  { id: 4, name: 'Cerveza', sellable: true },
  { id: 5, name: 'Vino', sellable: true },
  { id: 6, name: 'Insumo suelto', sellable: false },
  { id: 8, name: 'Otro combo', sellable: true, comboConfigured: true },
  { id: 9, name: 'Este combo', sellable: true },
];

const EMPTY = { components: [], groups: [] };

describe('ComboEditor', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<ComboEditor>;
  let root: HTMLElement;
  let toast: ToastService;
  let configured: boolean[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ComboEditor],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => http.verify());

  async function render(combo: object = EMPTY, catalog: unknown[] = CATALOG, disabledReason = ''): Promise<void> {
    fixture = TestBed.createComponent(ComboEditor);
    fixture.componentRef.setInput('productId', 9);
    fixture.componentRef.setInput('disabledReason', disabledReason);
    configured = [];
    fixture.componentInstance.configured.subscribe((value) => configured.push(value));
    fixture.detectChanges();
    const products = http.expectOne((r) => r.url === PRODUCTS_URL);
    expect(products.request.params.get('sellable')).toBe('true');
    products.flush({ content: catalog, page: 0, size: 100, totalElements: catalog.length, totalPages: 1 });
    http.expectOne(comboUrl(9)).flush(combo);
    await settle();
    await fixture.whenStable();
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  const q = <T extends HTMLElement>(testid: string) => root.querySelector<T>(`[data-testid="${testid}"]`);
  const all = (testid: string) => Array.from(root.querySelectorAll<HTMLElement>(`[data-testid="${testid}"]`));

  function setValue(el: HTMLInputElement | HTMLSelectElement, value: string): void {
    el.value = value;
    el.dispatchEvent(new Event('input'));
  }

  function click(testid: string): void {
    q<HTMLButtonElement>(testid)!.click();
    fixture.detectChanges();
  }

  async function addComponent(productId: string, quantity: string): Promise<void> {
    click('combo-component-add');
    const lines = all('combo-component');
    const last = lines[lines.length - 1];
    setValue(last.querySelector<HTMLSelectElement>('select')!, productId);
    setValue(last.querySelector<HTMLInputElement>('input')!, quantity);
    fixture.detectChanges();
  }

  async function addGroup(name: string, productIds: string[]): Promise<void> {
    click('combo-group-add');
    const groups = all('combo-group');
    const group = groups[groups.length - 1];
    setValue(group.querySelector<HTMLInputElement>('[data-testid="combo-group-name"]')!, name);
    fixture.detectChanges();
    for (let i = 0; i < productIds.length; i++) {
      if (i > 0) {
        group.querySelector<HTMLButtonElement>('[data-testid="combo-option-add"]')!.click();
        fixture.detectChanges();
      }
      const selects = group.querySelectorAll<HTMLSelectElement>('[data-testid="combo-option-product"]');
      setValue(selects[i], productIds[i]);
      fixture.detectChanges();
    }
  }

  function save(): TestRequest | null {
    q<HTMLButtonElement>('combo-save')!.click();
    return http.match((r) => r.url === comboUrl(9) && r.method === 'PUT')[0] ?? null;
  }

  it('P7 loads the saved composition and reports it as configured', async () => {
    await render({
      components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 2 }],
      groups: [
        {
          id: 1,
          name: 'Bebida',
          options: [
            { productId: 4, productName: 'Cerveza', active: true },
            { productId: 5, productName: 'Vino', active: false },
          ],
        },
      ],
    });
    expect(all('combo-component')).toHaveLength(1);
    expect(q<HTMLSelectElement>('combo-component-product')!.value).toBe('3');
    expect(q<HTMLInputElement>('combo-component-quantity')!.value).toBe('2');
    expect(q<HTMLInputElement>('combo-group-name')!.value).toBe('Bebida');
    expect(all('combo-option')).toHaveLength(2);
    expect(all('combo-option-active').map((c) => (c as HTMLInputElement).checked)).toEqual([true, false]);
    expect(q('combo-empty')).toBeNull();
    expect(configured).toEqual([true]);
  });

  it('P7 shows the empty notice when there is no composition', async () => {
    await render();
    expect(q('combo-empty')).not.toBeNull();
    expect(configured).toEqual([false]);
  });

  it('P7 candidates exclude loose ingredients, other combos and the combo itself', async () => {
    await render();
    click('combo-component-add');
    const names = Array.from(q<HTMLSelectElement>('combo-component-product')!.options).map((o) => o.textContent!.trim());
    expect(names).toContain('Cerveza');
    expect(names).toContain('Tabla de quesos');
    expect(names).not.toContain('Insumo suelto');
    expect(names).not.toContain('Otro combo');
    expect(names).not.toContain('Este combo');
  });

  it('F2-UI the «Disponible» checkbox and its text sit on one line, with a 20 px box', async () => {
    await render();
    await addGroup('Bebida', ['4']);
    const input = all('combo-option-active')[0] as HTMLInputElement;
    const label = input.closest('label')!;
    expect(label.textContent).toContain('Disponible');
    expect(getComputedStyle(label).display).toBe('flex');
    expect(getComputedStyle(input).width).toBe('20px');
  });

  it('P7 adds components and groups and saves with the exact PUT payload', async () => {
    await render();
    await addComponent('3', '2');
    await addGroup('  Bebida  ', ['4', '5']);
    // desactiva la segunda opción
    all('combo-option-active')[1].click();
    fixture.detectChanges();
    const put = save()!;
    expect(put.request.body).toEqual({
      components: [{ productId: 3, quantity: 2 }],
      groups: [
        {
          name: 'Bebida',
          options: [
            { productId: 4, active: true },
            { productId: 5, active: false },
          ],
        },
      ],
    });
    put.flush({
      components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 2 }],
      groups: [
        {
          id: 1,
          name: 'Bebida',
          options: [
            { productId: 4, productName: 'Cerveza', active: true },
            { productId: 5, productName: 'Vino', active: false },
          ],
        },
      ],
    });
    await settle();
    expect(toast.toasts().some((t) => t.message === 'Composición guardada.')).toBe(true);
    expect(configured).toEqual([false, true]);
  });

  it('P7 removes components, options and groups', async () => {
    await render({
      components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 1 }],
      groups: [
        {
          id: 1,
          name: 'Bebida',
          options: [
            { productId: 4, productName: 'Cerveza', active: true },
            { productId: 5, productName: 'Vino', active: true },
          ],
        },
      ],
    });
    click('combo-option-remove');
    expect(all('combo-option')).toHaveLength(1);
    click('combo-component-remove');
    expect(all('combo-component')).toHaveLength(0);
    click('combo-group-remove');
    expect(all('combo-group')).toHaveLength(0);
    expect(q('combo-empty')).not.toBeNull();
  });

  it('P7 saving with everything removed sends empty lists to drop the composition', async () => {
    await render({
      components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 1 }],
      groups: [],
    });
    click('combo-component-remove');
    const put = save()!;
    expect(put.request.body).toEqual({ components: [], groups: [] });
    put.flush(EMPTY);
    await settle();
    expect(configured).toEqual([true, false]);
  });

  it('P7 does not send an invalid quantity or an unselected product', async () => {
    await render();
    await addComponent('', '0');
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(q('combo-error-component-product')).not.toBeNull();
    expect(q('combo-error-component-quantity')!.textContent).toContain(COMBO_QUANTITY_INVALID);
  });

  it('P7 rejects a repeated component', async () => {
    await render();
    await addComponent('3', '1');
    await addComponent('3', '1');
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(all('combo-error-component-product').some((e) => e.textContent!.includes('ya es un componente'))).toBe(true);
  });

  it('P7 rejects a repeated option inside a group', async () => {
    await render();
    await addGroup('Bebida', ['4', '4']);
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(all('combo-error-option-product').some((e) => e.textContent!.includes('ya es una opción'))).toBe(true);
  });

  it('P7 requires a name for each group and rejects duplicated names', async () => {
    await render();
    await addGroup('', ['4']);
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(q('combo-error-group-name')!.textContent).toContain(COMBO_GROUP_NAME_REQUIRED);

    setValue(q<HTMLInputElement>('combo-group-name')!, 'Bebida');
    await addGroup('bebida', ['5']);
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(all('combo-error-group-name').some((e) => e.textContent!.includes(COMBO_GROUP_NAME_DUPLICATED))).toBe(true);
  });

  it('P7 requires at least one option per group', async () => {
    await render();
    click('combo-group-add');
    setValue(q<HTMLInputElement>('combo-group-name')!, 'Bebida');
    click('combo-option-remove');
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(q('combo-error-group-options')!.textContent).toContain(COMBO_GROUP_OPTIONS_REQUIRED);
  });

  it('P7 shows the 422 detail from the backend inside the editor, without alert()', async () => {
    const alertSpy = vi.spyOn(window, 'alert').mockImplementation(() => undefined);
    await render();
    await addComponent('3', '1');
    const detail = 'Este producto tiene receta propia.';
    save()!.flush({ detail }, { status: 422, statusText: 'Unprocessable Entity' });
    await settle();
    fixture.detectChanges();
    expect(q('combo-server-error')!.textContent).toContain(detail);
    expect(alertSpy).not.toHaveBeenCalled();
  });

  it('P7 shows the 400 detail from the backend inside the editor', async () => {
    await render();
    await addComponent('3', '1');
    save()!.flush({ detail: 'Solicitud inválida.' }, { status: 400, statusText: 'Bad Request' });
    await settle();
    fixture.detectChanges();
    expect(q('combo-server-error')!.textContent).toContain('Solicitud inválida.');
  });

  it('P7 disabled editor shows the reason and no form', async () => {
    await render(EMPTY, CATALOG, 'Este producto tiene receta propia; quítala para configurarlo como combo.');
    expect(q('combo-disabled')!.textContent).toContain('Este producto tiene receta propia');
    expect(q('combo-save')).toBeNull();
    expect(q('combo-component-add')).toBeNull();
  });

  it('P7 remove buttons carry an aria-label with the product, group and index', async () => {
    await render({
      components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 1 }],
      groups: [{ id: 1, name: 'Bebida', options: [{ productId: 4, productName: 'Cerveza', active: true }] }],
    });
    expect(q('combo-component-remove')!.getAttribute('aria-label')).toBe('Quitar componente Tabla de quesos');
    expect(q('combo-option-remove')!.getAttribute('aria-label')).toBe('Quitar opción Cerveza del grupo Bebida');
    expect(q('combo-group-remove')!.getAttribute('aria-label')).toBe('Quitar grupo Bebida');
    click('combo-group-add');
    expect(all('combo-group-remove')[1].getAttribute('aria-label')).toBe('Quitar grupo 2');
  });

  describe('S1 marca de productos no disponibles hoy', () => {
    const STATES = [
      { id: 3, name: 'Tabla de quesos', sellable: true, state: 'INACTIVE' },
      { id: 4, name: 'Cerveza', sellable: true, state: 'OUT_OF_SEASON' },
      { id: 5, name: 'Vino', sellable: true, state: 'ON_MENU' },
      { id: 7, name: 'Ron', sellable: true, state: 'OUT_OF_STOCK' },
      { id: 10, name: 'Antiguo', sellable: true, state: 'INACTIVE', isCombo: true },
    ];
    const optionTexts = (select: HTMLSelectElement) => Array.from(select.options).map((o) => o.textContent!.trim());

    it('S2-1 an inactive product shows «Inactivo» in its option and in its chosen row', async () => {
      await render({ components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 1 }], groups: [] }, STATES);
      expect(optionTexts(q<HTMLSelectElement>('combo-component-product')!)).toContain('Tabla de quesos · Inactivo');
      expect(q('combo-member-state')!.textContent!.trim()).toBe('Inactivo');
    });

    it('S2-2 an out-of-season product shows «Fuera de temporada» in option and row (also for group options)', async () => {
      await render(
        { components: [], groups: [{ id: 1, name: 'Bebida', options: [{ productId: 4, productName: 'Cerveza', active: true }] }] },
        STATES,
      );
      expect(optionTexts(q<HTMLSelectElement>('combo-option-product')!)).toContain('Cerveza · Fuera de temporada');
      expect(q('combo-member-state')!.textContent!.trim()).toBe('Fuera de temporada');
    });

    it('S2-3 ON_MENU and OUT_OF_STOCK products carry no mark', async () => {
      await render(
        {
          components: [
            { productId: 5, productName: 'Vino', quantity: 1 },
            { productId: 7, productName: 'Ron', quantity: 1 },
          ],
          groups: [],
        },
        STATES,
      );
      expect(all('combo-member-state')).toHaveLength(0);
      const texts = optionTexts(q<HTMLSelectElement>('combo-component-product')!);
      expect(texts).toContain('Vino');
      expect(texts).toContain('Ron');
    });

    it('S2-4 a configured member that is not a candidate keeps its mark; an id outside the list has none', async () => {
      await render(
        {
          components: [
            { productId: 10, productName: 'Antiguo', quantity: 1 },
            { productId: 99, productName: 'Desconocido', quantity: 1 },
          ],
          groups: [],
        },
        STATES,
      );
      const lines = all('combo-component');
      expect(lines[0].querySelector('[data-testid="combo-member-state"]')!.textContent!.trim()).toBe('Inactivo');
      expect(lines[1].querySelector('[data-testid="combo-member-state"]')).toBeNull();
    });

    it('S2-5 a composition with an inactive member can still be saved with the same payload', async () => {
      await render({ components: [{ productId: 3, productName: 'Tabla de quesos', quantity: 2 }], groups: [] }, STATES);
      const put = save()!;
      expect(put.request.body).toEqual({ components: [{ productId: 3, quantity: 2 }], groups: [] });
    });

    it('S2-6 the option «Disponible» checkbox keeps its meaning and is not affected by the mark', async () => {
      await render(
        {
          components: [],
          groups: [{ id: 1, name: 'Bebida', options: [{ productId: 3, productName: 'Tabla de quesos', active: false }] }],
        },
        STATES,
      );
      expect(q('combo-member-state')!.textContent!.trim()).toBe('Inactivo');
      const check = q<HTMLInputElement>('combo-option-active')!;
      expect(check.checked).toBe(false);
      expect(check.closest('label')!.textContent).toContain('Disponible');
    });
  });
});

describe('Candidatos del editor de combos (F2-UI)', () => {
  const base = { sellable: true, comboConfigured: false } as Product;

  it('F2-UI excludes configured combos, the product being edited and non-sellable products', () => {
    expect(isComboMemberCandidate({ ...base, id: 3 }, 9)).toBe(true);
    expect(isComboMemberCandidate({ ...base, id: 8, comboConfigured: true }, 9)).toBe(false);
    expect(isComboMemberCandidate({ ...base, id: 9 }, 9)).toBe(false);
    expect(isComboMemberCandidate({ ...base, id: 6, sellable: false }, 9)).toBe(false);
  });

  it('F2-UI2 excludes products with isCombo even when they are not configured', () => {
    expect(isComboMemberCandidate({ ...base, id: 20, comboConfigured: false, isCombo: true }, 9)).toBe(false);
  });

  it('F2-UI2 offers a product of another category with isCombo false', () => {
    expect(isComboMemberCandidate({ ...base, id: 21, isCombo: false }, 9)).toBe(true);
  });

  it('F2-UI2 a missing isCombo is treated as false', () => {
    const legacy = { id: 22, sellable: true } as Product;
    expect(legacy.isCombo).toBeUndefined();
    expect(isComboMemberCandidate(legacy, 9)).toBe(true);
  });
});
