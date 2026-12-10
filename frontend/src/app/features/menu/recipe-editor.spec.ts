import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { PRODUCTS_URL } from './products.service';
import { RECIPE_QUANTITY_INVALID, RecipeEditor } from './recipe-editor';
import { recipeUrl } from './recipe.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const INGREDIENTS = [
  { id: 3, name: 'Ron', controlUnit: 'Ml' },
  { id: 4, name: 'Limón', controlUnit: 'Unidad' },
  { id: 9, name: 'Propio', controlUnit: 'Unidad' },
];

describe('RecipeEditor', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<RecipeEditor>;
  let root: HTMLElement;
  let toast: ToastService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [RecipeEditor],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => http.verify());

  async function render(recipeLines: unknown[] = [], ingredients: unknown[] = INGREDIENTS): Promise<void> {
    fixture = TestBed.createComponent(RecipeEditor);
    fixture.componentRef.setInput('productId', 9);
    fixture.detectChanges();
    const products = http.expectOne((r) => r.url === PRODUCTS_URL);
    expect(products.request.params.get('tracksStock')).toBe('true');
    products.flush({ content: ingredients, page: 0, size: 100, totalElements: ingredients.length, totalPages: 1 });
    http.expectOne(recipeUrl(9)).flush({ productId: 9, lines: recipeLines });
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

  async function addLine(ingredientId: string, quantity: string): Promise<void> {
    q<HTMLButtonElement>('recipe-add')!.click();
    fixture.detectChanges();
    const lines = all('recipe-line');
    const last = lines[lines.length - 1];
    setValue(last.querySelector<HTMLSelectElement>('select')!, ingredientId);
    setValue(last.querySelector<HTMLInputElement>('input')!, quantity);
    fixture.detectChanges();
  }

  function save(): TestRequest | null {
    q<HTMLButtonElement>('recipe-save')!.click();
    return http.match((r) => r.url === recipeUrl(9) && r.method === 'PUT')[0] ?? null;
  }

  it('S3 loads the saved recipe with the unit of each ingredient and excludes the product itself', async () => {
    await render([{ ingredientId: 3, ingredientName: 'Ron', unit: 'Ml', quantity: 60 }]);
    expect(all('recipe-line')).toHaveLength(1);
    expect(q<HTMLSelectElement>('recipe-ingredient')!.value).toBe('3');
    expect(q<HTMLInputElement>('recipe-quantity')!.value).toBe('60');
    expect(q('recipe-unit')!.textContent).toContain('Ml');
    const names = Array.from(q<HTMLSelectElement>('recipe-ingredient')!.options).map((o) => o.textContent!.trim());
    expect(names).toContain('Limón');
    expect(names).not.toContain('Propio');
    expect(q('recipe-empty')).toBeNull();
  });

  it('S3 shows the empty notice when there is no recipe and nothing is preloaded', async () => {
    await render([]);
    expect(q('recipe-empty')!.textContent).toContain('Sin receta: este producto se vende sin descontar ingredientes');
    expect(all('recipe-line')).toHaveLength(0);
  });

  it('S3 with requiresRecipe=true the empty notice says the product cannot be sold until configured', async () => {
    fixture = TestBed.createComponent(RecipeEditor);
    fixture.componentRef.setInput('productId', 9);
    fixture.componentRef.setInput('requiresRecipe', true);
    fixture.detectChanges();
    http.expectOne((r) => r.url === PRODUCTS_URL).flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    http.expectOne(recipeUrl(9)).flush({ productId: 9, lines: [] });
    await settle();
    await fixture.whenStable();
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    expect(q('recipe-empty-required')!.textContent).toContain(
      'Sin receta: este producto requiere receta y no se podrá vender hasta que la configures.',
    );
    expect(q('recipe-empty')).toBeNull();
  });

  it('S3 adds a line, shows its read-only unit and saves with PUT { lines }', async () => {
    await render([]);
    await addLine('3', '60');
    expect(q('recipe-unit')!.textContent).toContain('Ml');
    const put = save()!;
    expect(put.request.body).toEqual({ lines: [{ ingredientId: 3, quantity: 60 }] });
    put.flush({ productId: 9, lines: [{ ingredientId: 3, ingredientName: 'Ron', unit: 'Ml', quantity: 60 }] });
    await settle();
    expect(toast.toasts().some((t) => t.message === 'Receta guardada.')).toBe(true);
  });

  it('S3 removes a line and saving an empty list removes the recipe', async () => {
    await render([{ ingredientId: 3, ingredientName: 'Ron', unit: 'Ml', quantity: 60 }]);
    q<HTMLButtonElement>('recipe-remove')!.click();
    fixture.detectChanges();
    expect(all('recipe-line')).toHaveLength(0);
    expect(q('recipe-empty')).not.toBeNull();
    const put = save()!;
    expect(put.request.body).toEqual({ lines: [] });
    put.flush({ productId: 9, lines: [] });
    await settle();
  });

  it('S3 does not send an invalid quantity or an unselected ingredient', async () => {
    await render([]);
    await addLine('', '0');
    expect(save()).toBeNull();
    fixture.detectChanges();
    expect(q('recipe-error-ingredient')).not.toBeNull();
    expect(q('recipe-error-quantity')!.textContent).toContain(RECIPE_QUANTITY_INVALID);
  });

  it('S3 shows the 422 detail from the backend in the form, without alert()', async () => {
    const alertSpy = vi.spyOn(window, 'alert').mockImplementation(() => undefined);
    await render([]);
    await addLine('4', '2');
    const detail = 'No hay control de existencias en el insumo.';
    save()!.flush({ detail }, { status: 422, statusText: 'Unprocessable Entity' });
    await settle();
    fixture.detectChanges();
    expect(q('recipe-server-error')!.textContent).toContain(detail);
    expect(alertSpy).not.toHaveBeenCalled();
  });

  it('P8 shows «Porción» or «Shot» as the unit of the ingredient next to an integer quantity', async () => {
    await render([], [
      { id: 5, name: 'Queso costeño', controlUnit: 'Porción', portionKind: 'PORTION', portionsPerPresentation: 32 },
      { id: 6, name: 'Aguardiente', controlUnit: 'Shot', portionKind: 'SHOT', portionsPerPresentation: 25 },
    ]);
    await addLine('5', '2');
    expect(all('recipe-unit')[0].textContent).toContain('Porción');
    await addLine('6', '1');
    expect(all('recipe-unit')[1].textContent).toContain('Shot');
    expect(all('recipe-quantity')[0].getAttribute('step')).toBe('1');
  });
});
