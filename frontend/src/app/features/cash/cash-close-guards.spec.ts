import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { storeTestSession } from '../../core/auth/testing';
import { fakeSseClient } from '../../core/notifications/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { ArqueoPage } from './arqueo-page';
import { CashSession, Reconciliation } from './cash.model';
import { CASH_CLOSE_URL, CASH_COUNT_URL, CASH_CURRENT_URL, CashService } from './cash.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const EXACT_RECON: Reconciliation = {
  paymentMethod: 'CARD',
  label: 'Datáfono',
  expected: 0,
  reported: 0,
  difference: 0,
  result: 'EXACT',
  billsCount: 0,
};

function session(overrides: Partial<CashSession> = {}): CashSession {
  return {
    id: 5,
    status: 'OPEN',
    openingAmount: 100000,
    openedAt: '2026-11-28T13:00:00Z',
    openedByName: 'Administrador',
    closedAt: null,
    closedByName: null,
    cashSales: 0,
    cashIn: 0,
    cashOut: 0,
    expectedCash: 100000,
    countedCash: 100000,
    difference: 0,
    result: 'EXACT',
    counts: [{ denomination: 100000, quantity: 1, subtotal: 100000 }],
    movements: [],
    reconciliations: [EXACT_RECON],
    observations: null,
    countStale: false,
    staleChanges: [],
    openAccounts: { count: 0, total: 0 },
    closedWithOpenAccounts: null,
    ...overrides,
  };
}

describe('CashService (S16)', () => {
  let http: HttpTestingController;
  let service: CashService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CashService);
  });

  afterEach(() => http.verify());

  it('S16 close() sends {} without open accounts and {confirmOpenAccounts} with them', async () => {
    const plain = service.close();
    const request = http.expectOne(CASH_CLOSE_URL);
    expect(request.request.body).toEqual({});
    request.flush(session({ status: 'CLOSED' }));
    await plain;
  });

  it('S16 close(confirm) posts the exact count and total that were warned', async () => {
    const closing = service.close({ count: 2, total: 54000 });
    const request = http.expectOne(CASH_CLOSE_URL);
    expect(request.request.body).toEqual({ confirmOpenAccounts: { count: 2, total: 54000 } });
    request.flush(session({ status: 'CLOSED' }));
    expect((await closing).status).toBe('CLOSED');
  });

  it('S16 saveCount() sends observations only when there is text (trimmed)', async () => {
    const withText = service.saveCount([{ denomination: 1000, quantity: 1 }], undefined, '  Faltó una moneda  ');
    const request = http.expectOne(CASH_COUNT_URL);
    expect(request.request.body).toEqual({
      counts: [{ denomination: 1000, quantity: 1 }],
      observations: 'Faltó una moneda',
    });
    request.flush(session());
    await withText;

    const blank = service.saveCount([{ denomination: 1000, quantity: 1 }], undefined, '   ');
    const second = http.expectOne(CASH_COUNT_URL);
    expect(second.request.body).toEqual({ counts: [{ denomination: 1000, quantity: 1 }] });
    second.flush(session());
    await blank;
  });
});

describe('ArqueoPage cierre (S16)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<ArqueoPage>;
  let root: HTMLElement;
  let toast: ToastService;

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  async function flush(): Promise<void> {
    await settle();
    await fixture.whenStable();
  }

  async function create(current: CashSession): Promise<void> {
    fixture = TestBed.createComponent(ArqueoPage);
    root = fixture.nativeElement as HTMLElement;
    http.expectOne(CASH_CURRENT_URL).flush(current);
    await flush();
  }

  async function click(selector: string): Promise<void> {
    ($(selector) as HTMLElement).click();
    await flush();
  }

  /** "Realizar cierre": guarda el conteo (responde `saved`) y abre el diálogo de confirmación. */
  async function startClose(saved: CashSession): Promise<void> {
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(saved);
    await flush();
  }

  beforeEach(() => {
    localStorage.clear();
    storeTestSession('ADMIN');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), fakeSseClient().provider],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('S16.5 without open accounts the close dialog has no warning and confirms with no body (compatibility)', async () => {
    await create(session());
    await startClose(session());

    expect($('[data-testid="close-open-accounts"]')).toBeNull();
    expect(($('[data-testid="confirm-accept"]') as HTMLButtonElement).disabled).toBe(false);

    await click('[data-testid="confirm-accept"]');
    const close = http.expectOne(CASH_CLOSE_URL);
    expect(close.request.body).toEqual({});
    close.flush(session({ status: 'CLOSED', closedAt: '2026-11-28T20:00:00Z', closedByName: 'Administrador' }));
    await flush();
    expect(text('[data-testid="cash-status"]')).toBe('Cerrado');
  });

  it('S16.5 with open accounts the dialog warns with count and value, says they stay open, and needs an explicit confirmation', async () => {
    const withOpen = session({ openAccounts: { count: 2, total: 54000 } });
    await create(withOpen);
    await startClose(withOpen);

    expect(text('[data-testid="open-accounts-summary"]')).toContain('Hay 2 cuentas abiertas sin cobrar por');
    expect(text('[data-testid="open-accounts-summary"]')).toContain('54.000');
    expect(text('[data-testid="open-accounts-note"]')).toBe(
      'Las cuentas permanecerán abiertas y pendientes de cobro. El cierre de caja no realizará ningún cobro ni modificará estas cuentas',
    );
    expect(($('[data-testid="confirm-accept"]') as HTMLButtonElement).disabled).toBe(true);

    await click('[data-testid="confirm-open-accounts"]');
    expect(($('[data-testid="confirm-accept"]') as HTMLButtonElement).disabled).toBe(false);

    await click('[data-testid="confirm-accept"]');
    const close = http.expectOne(CASH_CLOSE_URL);
    expect(close.request.body).toEqual({ confirmOpenAccounts: { count: 2, total: 54000 } });
    close.flush(
      session({
        status: 'CLOSED',
        closedAt: '2026-11-28T20:00:00Z',
        closedByName: 'Administrador',
        openAccounts: null,
        closedWithOpenAccounts: { count: 2, total: 54000 },
      }),
    );
    await flush();
    expect(text('[data-testid="closed-open-accounts"]')).toContain('Se cerró con 2 cuentas abiertas');
  });

  it('S16.5 cancelling the dialog with open accounts sends no close', async () => {
    const withOpen = session({ openAccounts: { count: 1, total: 18000 } });
    await create(withOpen);
    await startClose(withOpen);

    expect(text('[data-testid="open-accounts-summary"]')).toContain('Hay 1 cuenta abierta sin cobrar');
    await click('[data-testid="confirm-cancel"]');

    expect($('app-close-dialog')).toBeNull();
    http.expectNone(CASH_CLOSE_URL);
  });

  it('S16.5 a 409 because the open accounts changed shows a notice, closes the dialog and reloads the shift', async () => {
    const withOpen = session({ openAccounts: { count: 1, total: 18000 } });
    await create(withOpen);
    await startClose(withOpen);
    const error = vi.spyOn(toast, 'error');
    await click('[data-testid="confirm-open-accounts"]');

    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush(
      {
        status: 409,
        detail: 'Hay 2 cuentas abiertas sin cobrar por $ 54.000.',
        code: 'OPEN_ACCOUNTS_CONFIRMATION_REQUIRED',
        changed: true,
        openAccounts: { count: 2, total: 54000 },
      },
      { status: 409, statusText: 'Conflict' },
    );
    await flush();
    http.expectOne(CASH_CURRENT_URL).flush(session({ openAccounts: { count: 2, total: 54000 } }));
    await flush();

    expect(error).toHaveBeenCalledWith(
      'Las cuentas abiertas cambiaron. Revisa la advertencia y confirma de nuevo el cierre.',
    );
    expect($('app-close-dialog')).toBeNull();
  });

  it('S16.4 a stale count shows the banner with what changed and disables "Realizar cierre" until "Guardar conteo"', async () => {
    const stale = session({
      countStale: true,
      staleChanges: [{ key: 'CASH_IN', label: 'Entradas de efectivo', before: 0, now: 5000 }],
    });
    await create(stale);

    expect(text('[data-testid="count-stale"]')).toContain('Hubo movimientos después de guardar el conteo');
    expect(text('[data-testid="stale-change"]')).toContain('Entradas de efectivo: antes $ 0, ahora $ 5.000');
    expect(($('[data-testid="close-shift"]') as HTMLButtonElement).disabled).toBe(true);

    await click('[data-testid="save-count"]');
    http.expectOne(CASH_COUNT_URL).flush(session());
    await flush();

    expect($('[data-testid="count-stale"]')).toBeNull();
    expect(($('[data-testid="close-shift"]') as HTMLButtonElement).disabled).toBe(false);
  });

  it('S16.4 a COUNT_STALE 409 on close shows the reconfirm message and reloads the shift with the banner', async () => {
    await create(session());
    await startClose(session());
    const error = vi.spyOn(toast, 'error');

    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush(
      {
        status: 409,
        detail: 'Hubo movimientos después del conteo.',
        code: 'COUNT_STALE',
        changes: [{ key: 'CASH_IN', label: 'Entradas de efectivo', before: 0, now: 5000 }],
      },
      { status: 409, statusText: 'Conflict' },
    );
    await flush();
    http.expectOne(CASH_CURRENT_URL).flush(
      session({
        countStale: true,
        staleChanges: [{ key: 'CASH_IN', label: 'Entradas de efectivo', before: 0, now: 5000 }],
      }),
    );
    await flush();

    expect(error).toHaveBeenCalledWith(
      'Hubo movimientos después del conteo. Revisa el arqueo y vuelve a guardar el conteo antes de cerrar.',
    );
    expect($('[data-testid="count-stale"]')).not.toBeNull();
  });

  it('S16.2 the observations are sent with the count, come back in the field and stay after closing', async () => {
    await create(session());
    const field = $('[data-testid="count-observations"]') as HTMLTextAreaElement;
    field.value = 'Faltó una moneda de 500';
    field.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    await click('[data-testid="save-count"]');
    const save = http.expectOne(CASH_COUNT_URL);
    expect((save.request.body as { observations: string }).observations).toBe('Faltó una moneda de 500');
    save.flush(session({ observations: 'Faltó una moneda de 500' }));
    await flush();
    expect(($('[data-testid="count-observations"]') as HTMLTextAreaElement).value).toBe('Faltó una moneda de 500');

    await startClose(session({ observations: 'Faltó una moneda de 500' }));
    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush(
      session({
        status: 'CLOSED',
        closedAt: '2026-11-28T20:00:00Z',
        closedByName: 'Administrador',
        observations: 'Faltó una moneda de 500',
      }),
    );
    await flush();
    expect(text('[data-testid="closed-observations"]')).toContain('Faltó una moneda de 500');
  });

  it('S16.2 more than 500 characters blocks saving with the Spanish message', async () => {
    await create(session());
    const field = $('[data-testid="count-observations"]') as HTMLTextAreaElement;
    field.value = 'x'.repeat(501);
    field.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    await click('[data-testid="save-count"]');

    http.expectNone(CASH_COUNT_URL);
    expect(text('[data-testid="error-observations"]')).toBe('Las observaciones admiten máximo 500 caracteres.');
  });
});
