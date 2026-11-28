import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { OutputType } from './inventory.model';
import { OUTPUT_TYPES_URL, outputTypeUrl } from './inventory.service';
import { OUTPUT_TYPE_NAME_REQUIRED, OutputTypeDialog } from './output-type-dialog';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const TYPES: OutputType[] = [
  { id: 1, name: 'Merma', active: true },
  { id: 2, name: 'Cortesía', active: false },
];

describe('OutputTypeDialog', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<OutputTypeDialog>;
  let root: HTMLElement;
  let toast: ToastService;

  const q = (id: string) => root.querySelector<HTMLElement>(`[data-testid="${id}"]`);
  const all = (id: string) => Array.from(root.querySelectorAll<HTMLElement>(`[data-testid="${id}"]`));
  const texts = (id: string) => all(id).map((e) => e.textContent?.trim());
  const toasts = () => toast.toasts().map((t) => [t.kind, t.message]);

  async function flushed(): Promise<void> {
    await settle();
    await fixture.whenStable();
  }

  async function reload(types: OutputType[] = TYPES): Promise<void> {
    http.expectOne((r) => r.method === 'GET' && r.url === OUTPUT_TYPES_URL).flush(types);
    await flushed();
  }

  function type(id: string, value: string): void {
    const input = root.querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [OutputTypeDialog],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
    fixture = TestBed.createComponent(OutputTypeDialog);
    root = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
    await reload();
  });

  afterEach(() => http.verify());

  it('CA1 lists every type (also the inactive ones) with its state pill', () => {
    expect(texts('output-type-name')).toEqual(['Merma', 'Cortesía']);
    expect(texts('output-type-state')).toEqual(['Activo', 'Inactivo']);
    expect(texts('toggle-output-type')).toEqual(['Desactivar', 'Activar']);
  });

  it('CA1 creates a type with POST {name} and reloads the list', async () => {
    type('ot-new', '  Cortesía casa  ');
    await fixture.whenStable();
    q('add-output-type')!.click();
    await settle();

    const request = http.expectOne(OUTPUT_TYPES_URL + '');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ name: 'Cortesía casa' });
    request.flush({ id: 9, name: 'Cortesía casa', active: true });
    await settle();
    await reload([...TYPES, { id: 9, name: 'Cortesía casa', active: true }]);

    expect(toasts()).toEqual([['success', 'Tipo de salida «Cortesía casa» creado.']]);
    expect(texts('output-type-name')).toContain('Cortesía casa');
  });

  it('CA1 an empty name is rejected without calling the API', async () => {
    type('ot-new', '   ');
    await fixture.whenStable();
    q('add-output-type')!.click();
    await flushed();

    http.expectNone(OUTPUT_TYPES_URL);
    expect(q('error-new-output-type')?.textContent?.trim()).toBe(OUTPUT_TYPE_NAME_REQUIRED);
  });

  it('CA1 a duplicated name (409) is shown under the field', async () => {
    type('ot-new', 'merma');
    await fixture.whenStable();
    q('add-output-type')!.click();
    await settle();
    http
      .expectOne(OUTPUT_TYPES_URL)
      .flush({ title: 'Conflicto', status: 409, detail: 'Ya existe un tipo de salida con ese nombre.' }, { status: 409, statusText: 'Conflict' });
    await flushed();

    expect(q('error-new-output-type')?.textContent?.trim()).toBe('Ya existe un tipo de salida con ese nombre.');
  });

  it('CA1 renames a type with PUT {name}', async () => {
    q('rename-output-type')!.click();
    await fixture.whenStable();
    type('ot-edit', 'Merma nocturna');
    await fixture.whenStable();
    q('save-output-type')!.click();
    await settle();

    const request = http.expectOne(outputTypeUrl(1));
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ name: 'Merma nocturna' });
    request.flush({ id: 1, name: 'Merma nocturna', active: true });
    await settle();
    await reload([{ id: 1, name: 'Merma nocturna', active: true }, TYPES[1]]);

    expect(texts('output-type-name')[0]).toBe('Merma nocturna');
  });

  it('CA1 deactivates an active type and activates an inactive one with PATCH {active}', async () => {
    all('toggle-output-type')[0].click();
    await settle();
    let request = http.expectOne(`${outputTypeUrl(1)}/active`);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ active: false });
    request.flush({ id: 1, name: 'Merma', active: false });
    await settle();
    await reload([{ id: 1, name: 'Merma', active: false }, TYPES[1]]);
    expect(texts('output-type-state')).toEqual(['Inactivo', 'Inactivo']);

    all('toggle-output-type')[1].click();
    await settle();
    request = http.expectOne(`${outputTypeUrl(2)}/active`);
    expect(request.request.body).toEqual({ active: true });
    request.flush({ id: 2, name: 'Cortesía', active: true });
    await settle();
    await reload();
  });

  it('CA1 deleting asks for confirmation; Cancelar does not call the API', async () => {
    all('delete-output-type')[0].click();
    await fixture.whenStable();
    expect(root.querySelector('app-confirm-dialog')).not.toBeNull();
    root.querySelector<HTMLButtonElement>('app-confirm-dialog button:not(.primary):not(.danger)')?.click();
    http.expectNone(outputTypeUrl(1));
  });

  it('CA1 confirming the deletion sends DELETE and reloads the list', async () => {
    all('delete-output-type')[1].click();
    await fixture.whenStable();
    const confirm = Array.from(root.querySelectorAll<HTMLButtonElement>('app-confirm-dialog button')).find((b) =>
      b.textContent?.includes('Eliminar'),
    )!;
    confirm.click();
    await settle();

    const request = http.expectOne(outputTypeUrl(2));
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
    await settle();
    await reload([TYPES[0]]);

    expect(toasts()).toEqual([['success', 'Tipo de salida «Cortesía» eliminado.']]);
    expect(texts('output-type-name')).toEqual(['Merma']);
  });

  it('CA2 deleting a type used in movements (409) shows the server message and keeps the type', async () => {
    all('delete-output-type')[0].click();
    await fixture.whenStable();
    Array.from(root.querySelectorAll<HTMLButtonElement>('app-confirm-dialog button'))
      .find((b) => b.textContent?.includes('Eliminar'))!
      .click();
    await settle();
    http.expectOne(outputTypeUrl(1)).flush(
      { title: 'Conflicto', status: 409, detail: 'El tipo «Merma» tiene movimientos: desactívalo en lugar de eliminarlo.' },
      { status: 409, statusText: 'Conflict' },
    );
    await flushed();

    expect(toasts()).toEqual([['error', 'El tipo «Merma» tiene movimientos: desactívalo en lugar de eliminarlo.']]);
    expect(texts('output-type-name')).toEqual(['Merma', 'Cortesía']);
  });
});
