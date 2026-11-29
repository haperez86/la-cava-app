import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { fakeSseClient } from '../../core/notifications/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { CashCount, CashMovement, CashSession } from './cash.model';
import {
  CASH_CLOSE_URL,
  CASH_COUNT_URL,
  CASH_CURRENT_URL,
  CASH_MOVEMENTS_URL,
  CASH_SESSIONS_URL,
  CashService,
} from './cash.service';
import { ArqueoPage, NO_OPEN_SHIFT, OPENING_INVALID, closeMessage } from './arqueo-page';
import { CLEAR_COUNT_MESSAGE, COUNT_QUANTITY_INVALID } from './cash-count';
import { MOVEMENT_AMOUNT_POSITIVE, MOVEMENT_REASON_REQUIRED } from './cash-movement-form';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

function session(overrides: Partial<CashSession> = {}): CashSession {
  return {
    id: 1,
    status: 'OPEN',
    openingAmount: 100000,
    openedAt: '2026-11-28T13:00:00Z',
    openedByName: 'Camila Torres',
    closedAt: null,
    closedByName: null,
    cashSales: 0,
    cashIn: 0,
    cashOut: 0,
    expectedCash: 100000,
    countedCash: null,
    difference: null,
    result: null,
    counts: [],
    movements: [],
    reconciliations: [],
    ...overrides,
  };
}

const MOVEMENT: CashMovement = {
  id: 9,
  type: 'IN',
  typeLabel: 'Entrada',
  amount: 20000,
  reason: 'Aporte del dueño',
  userName: 'Camila Torres',
  createdAt: '2026-11-28T14:00:00Z',
};

describe('CashService (LCV-HU-16)', () => {
  let http: HttpTestingController;
  let service: CashService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CashService);
  });

  afterEach(() => http.verify());

  it('CA1 current() returns null on 204 and the session on 200', async () => {
    const none = service.current();
    http.expectOne(CASH_CURRENT_URL).flush(null, { status: 204, statusText: 'No Content' });
    expect(await none).toBeNull();

    const some = service.current();
    http.expectOne(CASH_CURRENT_URL).flush(session());
    expect((await some)?.status).toBe('OPEN');
  });

  it('CA1 open, addMovement, saveCount and close use the endpoints of docs/03-api.md', async () => {
    const opened = service.open(100000);
    const open = http.expectOne(CASH_SESSIONS_URL);
    expect(open.request.method).toBe('POST');
    expect(open.request.body).toEqual({ openingAmount: 100000 });
    open.flush(session());
    await opened;

    const moved = service.addMovement({ type: 'IN', amount: 20000, reason: 'Aporte' });
    const movement = http.expectOne(CASH_MOVEMENTS_URL);
    expect(movement.request.body).toEqual({ type: 'IN', amount: 20000, reason: 'Aporte' });
    movement.flush(MOVEMENT);
    await moved;

    const counted = service.saveCount([{ denomination: 50000, quantity: 2 }]);
    const count = http.expectOne(CASH_COUNT_URL);
    expect(count.request.method).toBe('PUT');
    expect(count.request.body).toEqual({ counts: [{ denomination: 50000, quantity: 2 }] });
    count.flush(session());
    await counted;

    const closed = service.close();
    const close = http.expectOne(CASH_CLOSE_URL);
    expect(close.request.method).toBe('POST');
    close.flush(session({ status: 'CLOSED' }));
    expect((await closed).status).toBe('CLOSED');
  });
});

describe('ArqueoPage (LCV-HU-16, HU-33)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<ArqueoPage>;
  let root: HTMLElement;
  let toast: ToastService;

  async function create(current: CashSession | null): Promise<void> {
    fixture = TestBed.createComponent(ArqueoPage);
    root = fixture.nativeElement as HTMLElement;
    http.expectOne(CASH_CURRENT_URL).flush(current, current ? { status: 200, statusText: 'OK' } : { status: 204, statusText: 'No Content' });
    await settle();
    await fixture.whenStable();
  }

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  async function type(selector: string, value: string): Promise<void> {
    const input = $(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  async function click(selector: string): Promise<void> {
    ($(selector) as HTMLElement).click();
    await settle();
    await fixture.whenStable();
  }

  beforeEach(() => {
    localStorage.clear();
    storeTestSession('ADMIN');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), fakeSseClient().provider] });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('CA1 without a shift shows "Sin apertura", the opening form and no count or summary', async () => {
    await create(null);

    expect(text('[data-testid="cash-status"]')).toBe('Sin apertura');
    expect($('#cash-opening')).not.toBeNull();
    expect(text('[data-testid="no-shift"]')).toBe(NO_OPEN_SHIFT);
    expect($('app-cash-count')).toBeNull();
  });

  it('CA1 opens the shift with the base: POST /cash/sessions and the page shows it as open', async () => {
    await create(null);
    const success = vi.spyOn(toast, 'success');

    await type('#cash-opening', '150000');
    await click('[data-testid="open-shift"]');
    const request = http.expectOne(CASH_SESSIONS_URL);
    expect(request.request.body).toEqual({ openingAmount: 150000 });
    request.flush(session({ openingAmount: 150000, expectedCash: 150000 }));
    await settle();
    await fixture.whenStable();

    expect(text('[data-testid="cash-status"]')).toBe('Abierto');
    expect(text('[data-testid="cash-base"]')).toContain('150.000');
    expect($('app-cash-count')).not.toBeNull();
    expect(success).toHaveBeenCalled();
  });

  it('CA1 (HU-31, D54) a zero, negative or empty base is rejected before sending and the input has min=1', async () => {
    await create(null);
    expect(root.querySelector('#cash-opening')?.getAttribute('min')).toBe('1');

    await type('#cash-opening', '0');
    await click('[data-testid="open-shift"]');
    expect(text('[data-testid="error-opening"]')).toBe(OPENING_INVALID);

    await type('#cash-opening', '-5');
    await click('[data-testid="open-shift"]');
    expect(text('[data-testid="error-opening"]')).toBe(OPENING_INVALID);

    await type('#cash-opening', '');
    await click('[data-testid="open-shift"]');
    expect(text('[data-testid="error-opening"]')).toBe(OPENING_INVALID);
  });

  it('CA1 a second open answered with 409 shows the server message and reloads the current shift', async () => {
    await create(null);

    await type('#cash-opening', '1000');
    await click('[data-testid="open-shift"]');
    http.expectOne(CASH_SESSIONS_URL).flush(
      { status: 409, detail: 'Ya hay un turno de caja abierto. Ciérralo antes de abrir otro.' },
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    http.expectOne(CASH_CURRENT_URL).flush(session());
    await settle();
    await fixture.whenStable();

    expect(text('[data-testid="cash-status"]')).toBe('Abierto');
  });

  it('CA1 lists the movements with concept and sign', async () => {
    await create(
      session({
        cashIn: 20000,
        cashOut: 5000,
        expectedCash: 115000,
        movements: [MOVEMENT, { ...MOVEMENT, id: 10, type: 'OUT', typeLabel: 'Salida', amount: 5000, reason: 'Hielo' }],
      }),
    );

    const rows = Array.from(root.querySelectorAll('[data-testid="cash-movement-row"]'));
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Entrada: Aporte del dueño');
    expect(rows[0].textContent).toContain('+');
    expect(rows[1].textContent).toContain('Salida: Hielo');
    expect(rows[1].textContent).toContain('−');
  });

  it('CA1 registers a movement with its concept: POST and the summary refreshes', async () => {
    await create(session());
    await click('[data-testid="new-movement"]');

    await type('#cm-amount', '20000');
    await type('#cm-reason', '  Aporte del dueño ');
    await click('[data-testid="save-movement"]');
    const request = http.expectOne(CASH_MOVEMENTS_URL);
    expect(request.request.body).toEqual({ type: 'IN', amount: 20000, reason: 'Aporte del dueño' });
    request.flush(MOVEMENT);
    await settle();
    http.expectOne(CASH_CURRENT_URL).flush(
      session({ cashIn: 20000, expectedCash: 120000, movements: [MOVEMENT] }),
    );
    await settle();
    await fixture.whenStable();

    expect($('app-cash-movement-form')).toBeNull();
    expect(text('[data-testid="summary-in"]')).toContain('20.000');
    expect(text('[data-testid="summary-expected"]')).toContain('120.000');
  });

  it('CA1 a movement without concept or with amount <= 0 is rejected before sending', async () => {
    await create(session());
    await click('[data-testid="new-movement"]');

    await type('#cm-amount', '0');
    await type('#cm-reason', '   ');
    await click('[data-testid="save-movement"]');

    expect(text('[data-testid="error-amount"]')).toBe(MOVEMENT_AMOUNT_POSITIVE);
    expect(text('[data-testid="error-reason"]')).toBe(MOVEMENT_REASON_REQUIRED);
  });

  it('CA1 a cash-out above the expected cash is rejected before sending', async () => {
    await create(session());
    await click('[data-testid="new-movement"]');

    const select = $('#cm-type') as HTMLSelectElement;
    select.value = 'OUT';
    select.dispatchEvent(new Event('input'));
    select.dispatchEvent(new Event('change'));
    await type('#cm-amount', '200000');
    await type('#cm-reason', 'Demasiado');
    await click('[data-testid="save-movement"]');

    expect(text('[data-testid="error-amount"]')).toContain('supera el efectivo esperado');
  });

  it('CA2 the summary shows base, cash bills of the shift, in, out and the expected cash (base + in - out)', async () => {
    await create(session({ cashIn: 55000, cashOut: 20000, expectedCash: 135000 }));

    expect(text('[data-testid="summary-cash-sales"]')).toContain('0');
    expect(text('[data-testid="summary-in"]')).toContain('55.000');
    expect(text('[data-testid="summary-out"]')).toContain('20.000');
    expect(text('[data-testid="summary-expected"]')).toContain('135.000');
    expect(text('[data-testid="cash-expected"]')).toContain('135.000');
  });

  it('HU-40 CA5 a just-opened shift with no saved count shows "Pendiente" and no negative difference', async () => {
    await create(session({ openingAmount: 200000, expectedCash: 200000 }));

    expect(text('[data-testid="count-result"]')).toBe('Pendiente');
    expect(text('[data-testid="count-difference"]')).not.toContain('-');
    expect(text('[data-testid="count-difference"]')).not.toContain('200.000');
  });

  it('HU-40 CA5 the opening base field starts empty, not 0', async () => {
    await create(null);

    expect(root.querySelector<HTMLInputElement>('#cash-opening')!.value).toBe('');
  });

  it('CA1 the count shows one row per denomination and calculates counted, difference and result live', async () => {
    await create(session());

    expect(root.querySelectorAll('[data-testid="count-row"]')).toHaveLength(11);
    expect(text('[data-testid="count-total"]')).toContain('0');
    const inputs = root.querySelectorAll<HTMLInputElement>('[data-testid="count-row"] input');
    inputs[0].value = '1'; // 100.000
    inputs[0].dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(text('[data-testid="count-total"]')).toContain('100.000');
    expect(text('[data-testid="count-difference"]')).toContain('0');
    expect(text('[data-testid="count-result"]')).toBe('Cuadre exacto');
    expect(root.querySelector('[data-testid="count-result"]')?.classList).toContain('is-exact');

    inputs[1].value = '1'; // + 50.000
    inputs[1].dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(text('[data-testid="count-total"]')).toContain('150.000');
    expect(text('[data-testid="count-result"]')).toBe('Sobrante');
    expect(root.querySelector('[data-testid="count-difference"]')?.classList).toContain('is-over');
  });

  it('CA3 (HU-31) the counted/expected/difference/result summary sits above the count table and is not repeated below', async () => {
    await create(session());

    const summary = root.querySelector('[data-testid="count-total"]')!;
    const table = root.querySelector('app-cash-count')!;
    expect(
      summary.compareDocumentPosition(table) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(table.querySelector('[data-testid="count-total"]')).toBeNull();
    expect(root.querySelectorAll('[data-testid="count-result"]')).toHaveLength(1);
  });

  it('CA2 (HU-31) the count and movement inputs have min and block the minus sign', async () => {
    await create(session());
    const input = root.querySelector<HTMLInputElement>('[data-testid="count-row"] input')!;
    expect(input.getAttribute('min')).toBe('0');
    const key = new KeyboardEvent('keydown', { key: '-', cancelable: true });
    input.dispatchEvent(key);
    expect(key.defaultPrevented).toBe(true);

    await click('[data-testid="new-movement"]');
    expect(root.querySelector('#cm-amount')?.getAttribute('min')).toBe('1');
  });

  it('CA1 saving the count sends every denomination and refreshes the counted cash', async () => {
    await create(session());
    const inputs = root.querySelectorAll<HTMLInputElement>('[data-testid="count-row"] input');
    inputs[0].value = '1';
    inputs[0].dispatchEvent(new Event('input'));
    inputs[6].value = '3'; // 1.000
    inputs[6].dispatchEvent(new Event('input'));
    await fixture.whenStable();

    await click('[data-testid="save-count"]');
    const request = http.expectOne(CASH_COUNT_URL);
    const lines = (request.request.body as { counts: { denomination: number; quantity: number }[] }).counts;
    expect(lines).toHaveLength(11);
    expect(lines.find((l) => l.denomination === 100000)?.quantity).toBe(1);
    expect(lines.find((l) => l.denomination === 1000)?.quantity).toBe(3);
    const counts: CashCount[] = lines.map((l) => ({ ...l, subtotal: l.denomination * l.quantity }));
    request.flush(session({ countedCash: 103000, difference: 3000, result: 'OVER', counts }));
    await settle();
    await fixture.whenStable();

    expect(text('[data-testid="count-total"]')).toContain('103.000');
    // Los valores escritos se conservan (el conteo guardado coincide).
    expect((root.querySelectorAll<HTMLInputElement>('[data-testid="count-row"] input')[6]).value).toBe('3');
  });

  it('CA1 an invalid quantity (negative or empty) blocks saving the count', async () => {
    await create(session());
    const input = root.querySelector<HTMLInputElement>('[data-testid="count-row"] input')!;
    input.value = '-2';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    await click('[data-testid="save-count"]');
    expect(text('[data-testid="error-quantity"]')).toBe(COUNT_QUANTITY_INVALID);
  });

  it('CA1 / CA4 (HU-33) closing saves the count, asks for confirmation, closes with POST /cash/current/close and shows Cerrado with the result and Abrir nuevo turno', async () => {
    await create(session());
    const inputs = root.querySelectorAll<HTMLInputElement>('[data-testid="count-row"] input');
    inputs[0].value = '1';
    inputs[0].dispatchEvent(new Event('input'));
    await fixture.whenStable();

    await click('[data-testid="close-shift"]');
    const saved = session({
      countedCash: 100000,
      difference: 0,
      result: 'EXACT',
      counts: [{ denomination: 100000, quantity: 1, subtotal: 100000 }],
    });
    http.expectOne(CASH_COUNT_URL).flush(saved);
    await settle();
    await fixture.whenStable();

    expect($('app-close-dialog')).not.toBeNull();
    expect(text('app-close-dialog')).toContain('Efectivo esperado: $ 100.000');
    expect(text('app-close-dialog')).toContain('Cuadre exacto');

    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush(
      session({ status: 'CLOSED', closedAt: '2026-11-28T23:00:00Z', closedByName: 'Camila Torres', expectedCash: 100000, countedCash: 100000, difference: 0, result: 'EXACT' }),
    );
    await settle();
    await fixture.whenStable();

    expect(text('[data-testid="cash-status"]')).toBe('Cerrado');
    expect(text('[data-testid="count-result"]')).toBe('Cuadre exacto');
    expect(text('[data-testid="count-total"]')).toContain('100.000');
    expect($('[data-testid="new-shift"]')?.textContent?.trim()).toBe('Abrir nuevo turno');
    expect($('#cash-opening')).toBeNull();
  });

  it('CA1 cancelling the confirmation keeps the shift open and sends no close', async () => {
    await create(session());
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(session({ countedCash: 0, difference: -100000, result: 'SHORT' }));
    await settle();
    await fixture.whenStable();

    await click('[data-testid="confirm-cancel"]');

    expect($('app-close-dialog')).toBeNull();
    expect(text('[data-testid="cash-status"]')).toBe('Abierto');
  });

  it('CA1 closeMessage names expected, counted, difference and result', () => {
    expect(
      closeMessage(session({ expectedCash: 120000, countedCash: 110000, difference: -10000, result: 'SHORT' })),
    ).toBe('Efectivo esperado: $ 120.000. Efectivo contado: $ 110.000. Diferencia: -$ 10.000 (Faltante).');
  });

  it('CA1 (HU-33) a single block of six cards: state, base, expected, counted, difference and result, with "Efectivo esperado" once', async () => {
    await create(session());

    const labels = Array.from(root.querySelectorAll('.stat-label')).map((l) => l.textContent?.trim());
    expect(labels).toEqual([
      'Estado del turno',
      'Base inicial',
      'Efectivo esperado',
      'Total contado',
      'Diferencia',
      'Resultado',
    ]);
    expect(root.querySelectorAll('.stats')).toHaveLength(1);
    expect(root.textContent?.match(/Efectivo esperado/g)).toHaveLength(1);
  });

  it('CA1 (HU-33) the page has no accounts or issued bills: those live in Caja', async () => {
    await create(session());

    expect($('app-open-accounts')).toBeNull();
    expect($('app-issued-bills')).toBeNull();
    expect(text('h2')).toBe('Arqueo de caja');
  });

  it('CA4 (HU-33) "Abrir nuevo turno" after closing shows the opening form and a new shift can be opened', async () => {
    await create(session());
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(session({ countedCash: 0, difference: -100000, result: 'SHORT' }));
    await settle();
    await fixture.whenStable();
    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush(
      session({ status: 'CLOSED', closedAt: '2026-11-28T23:00:00Z', countedCash: 0, difference: -100000, result: 'SHORT' }),
    );
    await settle();
    await fixture.whenStable();
    expect(text('[data-testid="cash-status"]')).toBe('Cerrado');
    expect(text('[data-testid="count-result"]')).toBe('Faltante');

    await click('[data-testid="new-shift"]');
    expect($('#cash-opening')).not.toBeNull();

    await type('#cash-opening', '50000');
    await click('[data-testid="open-shift"]');
    http.expectOne(CASH_SESSIONS_URL).flush(session({ openingAmount: 50000, expectedCash: 50000 }));
    await settle();
    await fixture.whenStable();
    expect(text('[data-testid="cash-status"]')).toBe('Abierto');
  });

  it('CA5 (HU-33) the movement form orders Tipo, Concepto, Valor', async () => {
    await create(session());
    await click('[data-testid="new-movement"]');

    const labels = Array.from(root.querySelectorAll('app-cash-movement-form label')).map((l) =>
      l.textContent?.trim(),
    );
    expect(labels).toEqual(['Tipo *', 'Concepto *', 'Valor (COP) *']);
  });

  it('CA6 (HU-33, D56) "Guardar conteo" saves and "Limpiar conteo" asks for confirmation before zeroing', async () => {
    await create(session());
    const inputs = () => root.querySelectorAll<HTMLInputElement>('[data-testid="count-row"] input');
    inputs()[0].value = '2';
    inputs()[0].dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(text('[data-testid="save-count"]')).toBe('Guardar conteo');
    expect(text('[data-testid="clear-count"]')).toBe('Limpiar conteo');

    await click('[data-testid="clear-count"]');
    expect(text('app-confirm-dialog')).toContain(CLEAR_COUNT_MESSAGE);
    await click('[data-testid="confirm-cancel"]');
    expect($('app-confirm-dialog')).toBeNull();
    expect(inputs()[0].value).toBe('2');

    await click('[data-testid="clear-count"]');
    await click('[data-testid="confirm-accept"]');
    expect($('app-confirm-dialog')).toBeNull();
    expect(inputs()[0].value).toBe('0');
  });
});

describe('/arqueo route (HU-33 CA1, D56)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting(), fakeSseClient().provider],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.match(() => true);
    localStorage.clear();
  });

  it('CA1 ADMIN opens Arqueo de caja', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/arqueo');
    harness.detectChanges();

    expect(harness.fixture.debugElement.query((el) => el.componentInstance instanceof ArqueoPage)).not.toBeNull();
    expect(TestBed.inject(Router).url).toBe('/arqueo');
  });

  it.each<[Role, string]>([
    ['CASHIER', '/dashboard'],
    ['WAITER', '/mesas'],
    ['KITCHEN', '/preparacion'],
  ])('CA1 %s is redirected from /arqueo to %s', async (role, home) => {
    storeTestSession(role);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/arqueo');

    expect(TestBed.inject(Router).url).toBe(home);
  });
});
