import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { storeTestSession } from '../../core/auth/testing';
import { Page } from '../../shared/http/page';
import { CashHistory, RANGE_INVALID } from './cash-history';
import {
  CashHistoryMovement,
  CashSession,
  CashSessionDetail,
  CashSessionSummary,
  MethodTotal,
} from './cash.model';
import { CASH_HISTORY_URL, CASH_SESSIONS_URL } from './cash.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

function summary(overrides: Partial<CashSessionSummary> = {}): CashSessionSummary {
  return {
    id: 7,
    status: 'CLOSED',
    openedAt: '2026-11-01T13:00:00Z',
    openedByName: 'Administrador',
    closedAt: '2026-11-01T22:00:00Z',
    closedByName: 'Administrador',
    openingAmount: 100000,
    expectedCash: 130000,
    countedCash: 129000,
    difference: -1000,
    result: 'SHORT',
    observations: 'Faltó un billete',
    closedWithOpenAccounts: { count: 2, total: 54000 },
    totalsByMethod: [],
    ...overrides,
  };
}

function page<T>(content: T[], overrides: Partial<Page<T>> = {}): Page<T> {
  return { content, page: 0, size: 10, totalElements: content.length, totalPages: 1, ...overrides };
}

const TOTALS: MethodTotal[] = [
  { paymentMethod: 'CASH', legacy: false, label: 'Efectivo', total: 30000, billsCount: 1 },
  { paymentMethod: 'NEQUI', legacy: false, label: 'Nequi', total: 10000, billsCount: 1 },
  { paymentMethod: 'TRANSFER', legacy: true, label: 'Transferencia sin especificar', total: 40000, billsCount: 1 },
];

function detail(): CashSessionDetail {
  const session: CashSession = {
    id: 7,
    status: 'CLOSED',
    openingAmount: 100000,
    openedAt: '2026-11-01T13:00:00Z',
    openedByName: 'Administrador',
    closedAt: '2026-11-01T22:00:00Z',
    closedByName: 'Administrador',
    cashSales: 30000,
    cashIn: 5000,
    cashOut: 2000,
    expectedCash: 133000,
    countedCash: 133000,
    difference: 0,
    result: 'EXACT',
    counts: [
      { denomination: 50000, quantity: 2, subtotal: 100000 },
      { denomination: 20000, quantity: 0, subtotal: 0 },
    ],
    movements: [
      {
        id: 1,
        type: 'IN',
        typeLabel: 'Entrada',
        amount: 5000,
        reason: 'Cambio',
        userName: 'Administrador',
        createdAt: '2026-11-01T14:00:00Z',
      },
    ],
    reconciliations: [
      {
        paymentMethod: 'TRANSFER',
        legacy: true,
        label: 'Transferencia sin especificar',
        expected: 40000,
        reported: 40000,
        difference: 0,
        result: 'EXACT',
        billsCount: 1,
      },
    ],
    observations: 'Todo en orden',
    closedWithOpenAccounts: { count: 2, total: 54000 },
  };
  return { session, totalsByMethod: TOTALS };
}

const MOVEMENT: CashHistoryMovement = {
  id: 3,
  sessionId: 7,
  type: 'OUT',
  typeLabel: 'Salida',
  amount: 800,
  reason: 'Servilletas',
  userName: 'Administrador',
  createdAt: '2026-11-02T14:00:00Z',
};

describe('CashHistory (S16)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<CashHistory>;
  let root: HTMLElement;

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const $$ = (selector: string) => Array.from(root.querySelectorAll<HTMLElement>(selector));
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const sessionsUrl = (r: { url: string }) => r.url === CASH_SESSIONS_URL;
  const historyUrl = (r: { url: string }) => r.url === CASH_HISTORY_URL;

  async function flush(): Promise<void> {
    await settle();
    await fixture.whenStable();
  }

  async function create(content: CashSessionSummary[] = [summary()], overrides: Partial<Page<CashSessionSummary>> = {}) {
    fixture = TestBed.createComponent(CashHistory);
    root = fixture.nativeElement as HTMLElement;
    http.expectOne(sessionsUrl).flush(page(content, overrides));
    await flush();
  }

  async function change(selector: string, value: string): Promise<void> {
    const control = $(selector) as HTMLInputElement | HTMLSelectElement;
    control.value = value;
    control.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  }

  beforeEach(() => {
    localStorage.clear();
    storeTestSession('ADMIN');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('S16.1 lists the sessions with result, observations in the detail and the open accounts they closed with', async () => {
    await create([summary(), summary({ id: 6, closedWithOpenAccounts: null, result: 'EXACT', difference: 0 })]);

    const rows = $$('[data-testid="session-row"]');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('#7');
    expect(rows[0].textContent).toContain('Faltante');
    expect(rows[0].querySelector('[data-testid="session-open-accounts"]')?.textContent).toContain('2 · $ 54.000');
    expect(rows[1].querySelector('[data-testid="session-open-accounts"]')?.textContent?.trim()).toBe('—');
  });

  it('S16.3 an open session without a saved count shows —, — and Pendiente (never $0 or Faltante)', async () => {
    await create([
      summary({
        id: 2,
        status: 'OPEN',
        closedAt: null,
        closedByName: null,
        expectedCash: 200000,
        countedCash: null,
        difference: null,
        result: null,
        closedWithOpenAccounts: null,
      }),
    ]);

    const cells = Array.from(root.querySelectorAll('[data-testid="session-row"] td')).map((c) =>
      c.textContent?.replace(/s+/g, ' ').trim(),
    );
    expect(cells[5]).toBe('—');
    expect(cells[6]).toBe('—');
    expect(cells[7]).toBe('Pendiente');
    expect(text('[data-testid="session-row"]')).not.toContain('Faltante');
  });

  it('S16.1 an old session with null values (before V16) renders without error', async () => {
    await create([
      summary({
        id: 1,
        observations: null,
        closedWithOpenAccounts: null,
        countedCash: null,
        difference: null,
        result: null,
      }),
    ]);

    expect(text('[data-testid="session-row"]')).toContain('Pendiente');
    expect($('[data-testid="history-error"]')).toBeNull();
  });

  it('S16.1 filters by status and dates go to the backend and return to the first page', async () => {
    await create([summary()], { totalElements: 25, totalPages: 3 });

    await change('[data-testid="filter-status"]', 'CLOSED');
    let request = http.expectOne(sessionsUrl);
    expect(request.request.params.get('status')).toBe('CLOSED');
    expect(request.request.params.get('page')).toBe('0');
    request.flush(page([summary()]));
    await flush();

    await change('[data-testid="filter-from"]', '2026-11-01');
    http.expectOne(sessionsUrl).flush(page([summary()]));
    await flush();
    await change('[data-testid="filter-to"]', '2026-11-30');
    request = http.expectOne(sessionsUrl);
    expect(request.request.params.get('from')).toBe('2026-11-01');
    expect(request.request.params.get('to')).toBe('2026-11-30');
    request.flush(page([]));
    await flush();
    expect(text('[data-testid="sessions-empty"]')).toBe('No hay turnos para estos filtros.');
  });

  it('S16.1 a from date after the to date shows the range error and does not query', async () => {
    await create();

    await change('[data-testid="filter-to"]', '2026-11-01');
    http.expectOne(sessionsUrl).flush(page([summary()]));
    await flush();
    await change('[data-testid="filter-from"]', '2026-11-30');

    http.expectNone(sessionsUrl);
    expect(text('[data-testid="range-error"]')).toBe(RANGE_INVALID);
  });

  it('S16.1 the next page asks the backend for page 1', async () => {
    await create([summary()], { totalElements: 25, totalPages: 3 });

    (root.querySelector('[data-testid="pagination-next"]') as HTMLButtonElement).click();
    const request = http.expectOne(sessionsUrl);
    expect(request.request.params.get('page')).toBe('1');
    request.flush(page([summary({ id: 3 })], { page: 1, totalElements: 25, totalPages: 3 }));
    await flush();
    expect(text('[data-testid="session-row"]')).toContain('#3');
  });

  it('S16.1 opening a session shows its detail: totals by method with labels, reconciliation, count, movements and observations', async () => {
    await create();

    $('[data-testid="session-row"]')!.click();
    http.expectOne(`${CASH_SESSIONS_URL}/7`).flush(detail());
    await flush();

    expect(text('[data-testid="detail-observations"]')).toContain('Todo en orden');
    expect(text('[data-testid="detail-open-accounts"]')).toContain('Se cerró con 2 cuentas abiertas');
    const labels = $$('[data-testid="detail-total-row"] td:first-child').map((c) => c.textContent?.trim());
    expect(labels).toEqual(['Efectivo', 'Nequi', 'Transferencia sin especificar']);
    expect(text('[data-testid="detail-recon-row"]')).toContain('Transferencia sin especificar');
    expect($$('[data-testid="detail-count-row"]')).toHaveLength(1);
    expect(text('[data-testid="detail-movement-row"]')).toContain('Entrada: Cambio');

    $('[data-testid="close-detail"]')!.click();
    await fixture.whenStable();
    expect($('[data-testid="session-detail"]')).toBeNull();
  });

  it('S16.1 a detail error is shown in the panel', async () => {
    await create();
    $('[data-testid="session-row"]')!.click();
    http
      .expectOne(`${CASH_SESSIONS_URL}/7`)
      .flush({ status: 404, detail: 'El turno no existe.' }, { status: 404, statusText: 'Not Found' });
    await flush();

    expect(text('[data-testid="detail-error"]')).toBe('El turno no existe.');
  });

  it('S16.2 the movements tab lists the movements of every session read-only and filters by type, session and dates', async () => {
    await create();

    $('[data-testid="tab-movements"]')!.click();
    http.expectOne(historyUrl).flush(page([MOVEMENT]));
    await flush();
    expect(text('[data-testid="movement-row"]')).toContain('Servilletas');
    expect(text('[data-testid="movement-row"]')).toContain('#7');
    expect(root.querySelectorAll('[data-testid="movement-row"] button, [data-testid="movement-row"] a')).toHaveLength(0);

    await change('[data-testid="mov-filter-type"]', 'OUT');
    let request = http.expectOne(historyUrl);
    expect(request.request.params.get('type')).toBe('OUT');
    request.flush(page([MOVEMENT]));
    await flush();

    await change('[data-testid="mov-filter-session"]', '7');
    request = http.expectOne(historyUrl);
    expect(request.request.params.get('sessionId')).toBe('7');
    request.flush(page([MOVEMENT]));
    await flush();

    await change('[data-testid="mov-filter-from"]', '2026-11-02');
    request = http.expectOne(historyUrl);
    expect(request.request.params.get('from')).toBe('2026-11-02');
    request.flush(page([]));
    await flush();
    expect(text('[data-testid="movements-empty"]')).toBe('No hay movimientos para estos filtros.');
  });
});
