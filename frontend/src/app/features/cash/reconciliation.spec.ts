import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { storeTestSession } from '../../core/auth/testing';
import { fakeSseClient } from '../../core/notifications/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { Page } from '../../shared/http/page';
import { ArqueoPage } from './arqueo-page';
import { REPORTED_INVALID, parseReported } from './cash-count';
import {
  CashSession,
  ReconciledMethod,
  Reconciliation,
  ReconciliationBill,
  ReconciliationStatus,
  reconciliationStatusOf,
} from './cash.model';
import { CASH_CLOSE_URL, CASH_COUNT_URL, CASH_CURRENT_URL, CASH_URL, CashService } from './cash.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const LABELS: Record<ReconciledMethod, string> = {
  TRANSFER: 'Transferencia',
  CARD: 'Datáfono',
  NEQUI: 'Nequi',
  DAVIPLATA: 'Daviplata',
};

function recon(method: ReconciledMethod, overrides: Partial<Reconciliation> = {}): Reconciliation {
  return {
    paymentMethod: method,
    label: LABELS[method],
    expected: method === 'CARD' ? 45000 : 50000,
    reported: null,
    difference: null,
    result: 'PENDING',
    billsCount: 2,
    ...overrides,
  };
}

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
    countedCash: null,
    difference: null,
    result: null,
    counts: [],
    movements: [],
    reconciliations: [recon('TRANSFER'), recon('CARD')],
    ...overrides,
  };
}

function bills(content: ReconciliationBill[], overrides: Partial<Page<ReconciliationBill>> = {}) {
  return {
    content,
    page: 0,
    size: 10,
    totalElements: content.length,
    totalPages: 1,
    ...overrides,
  } satisfies Page<ReconciliationBill>;
}

/** Los cinco baldes del arqueo (S1, S14): el histórico solo existe en turnos con transferencias anteriores a V15. */
const ALL_BUCKETS: Reconciliation[] = [
  recon('TRANSFER'),
  recon('CARD'),
  recon('NEQUI'),
  recon('DAVIPLATA'),
  recon('TRANSFER', { legacy: true }),
];

const BILL: ReconciliationBill = {
  number: 'LC-2026-00007',
  createdAt: '2026-11-28T15:30:00Z',
  tableNumber: 4,
  accountLabel: 'Mesa 4',
  total: 30000,
  approvalCode: null,
  transferReference: 'TRF-20261128-0457',
};

describe('reconciliation model (LCV-HU-32)', () => {
  it('CA2 the status is Pendiente without reported and Exacto, Faltante or Sobrante from reported - expected', () => {
    const cases: [number | null, ReconciliationStatus][] = [
      [null, 'PENDING'],
      [45000, 'EXACT'],
      [44000, 'SHORT'],
      [46000, 'OVER'],
    ];
    for (const [reported, status] of cases) {
      expect(reconciliationStatusOf(reported, 45000)).toBe(status);
    }
  });

  it('CA2 parseReported: empty is pending, digits with up to 2 decimals are numbers, anything else is NaN', () => {
    expect(parseReported('  ')).toBeNull();
    expect(parseReported('45000')).toBe(45000);
    expect(parseReported('45000,5')).toBe(45000.5);
    expect(parseReported('45000.50')).toBe(45000.5);
    expect(parseReported('-1')).toBeNaN();
    expect(parseReported('1.234')).toBeNaN();
    expect(parseReported('abc')).toBeNaN();
  });
});

describe('CashService reconciliation (LCV-HU-32)', () => {
  let http: HttpTestingController;
  let service: CashService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CashService);
  });

  afterEach(() => http.verify());

  it('CA2 saveCount sends the reported totals in the same PUT and omits the empty ones', async () => {
    const both = service.saveCount([], { cardReported: 44000, transferReported: 50000 });
    const first = http.expectOne(CASH_COUNT_URL);
    expect(first.request.body).toEqual({ counts: [], cardReported: 44000, transferReported: 50000 });
    first.flush(session());
    await both;

    const onlyCard = service.saveCount([], { cardReported: 0, transferReported: null });
    const second = http.expectOne(CASH_COUNT_URL);
    expect(second.request.body).toEqual({ counts: [], cardReported: 0 });
    second.flush(session());
    await onlyCard;
  });

  it('S1 saveCount also sends Nequi, Daviplata and the historical transfer reported, omitting the empty ones', async () => {
    const result = service.saveCount([], {
      cardReported: null,
      transferReported: 30000,
      nequiReported: 10000,
      daviplataReported: 0,
      legacyTransferReported: 40000,
    });
    const request = http.expectOne(CASH_COUNT_URL);
    expect(request.request.body).toEqual({
      counts: [],
      transferReported: 30000,
      nequiReported: 10000,
      daviplataReported: 0,
      legacyTransferReported: 40000,
    });
    request.flush(session());
    await result;
  });

  it('S14 reconciliationBills sends legacy=true only for the historical transfer bucket', async () => {
    const legacy = service.reconciliationBills(5, 'TRANSFER', 0, 10, true);
    const first = http.expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/TRANSFER/bills`);
    expect(first.request.params.get('legacy')).toBe('true');
    first.flush(bills([BILL]));
    await legacy;

    const current = service.reconciliationBills(5, 'TRANSFER', 0, 10);
    const second = http.expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/TRANSFER/bills`);
    expect(second.request.params.has('legacy')).toBe(false);
    second.flush(bills([BILL]));
    await current;
  });

  it('CA4 reconciliationBills asks for the page of the shift and method', async () => {
    const result = service.reconciliationBills(5, 'TRANSFER', 2, 10);
    const request = http.expectOne(
      (r) => r.url === `${CASH_URL}/sessions/5/reconciliations/TRANSFER/bills`,
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('10');
    request.flush(bills([BILL]));
    expect((await result).content[0].transferReference).toBe('TRF-20261128-0457');
  });
});

describe('ArqueoPage reconciliation (LCV-HU-32, D55)', () => {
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

  async function type(selector: string, value: string): Promise<void> {
    const input = $(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  async function click(selector: string): Promise<void> {
    ($(selector) as HTMLElement).click();
    await flush();
  }

  beforeEach(() => {
    localStorage.clear();
    storeTestSession('ADMIN');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), fakeSseClient().provider],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('CA2 the count has "Reportado datáfono" and "Reportado transferencias" with expected, difference and status per method', async () => {
    await create(session());

    expect(text('label[for="reported-card"]')).toBe('Reportado datáfono');
    expect(text('label[for="reported-transfer"]')).toBe('Reportado transferencias');
    expect(text('[data-testid="recon-expected-CARD"]')).toContain('45.000');
    expect(text('[data-testid="recon-expected-TRANSFER"]')).toContain('50.000');
    expect(text('[data-testid="recon-status-CARD"]')).toBe('Pendiente');
    expect(text('[data-testid="recon-difference-CARD"]')).toBe('—');
  });

  it('CA2 typing the reported total shows the difference and Exacto, Faltante or Sobrante live', async () => {
    await create(session());

    await type('#reported-card', '44000');
    expect(text('[data-testid="recon-difference-CARD"]')).toContain('1.000');
    expect(text('[data-testid="recon-status-CARD"]')).toBe('Faltante');

    await type('#reported-card', '45000');
    expect(text('[data-testid="recon-status-CARD"]')).toBe('Exacto');

    await type('#reported-transfer', '51000');
    expect(text('[data-testid="recon-status-TRANSFER"]')).toBe('Sobrante');

    await type('#reported-transfer', '');
    expect(text('[data-testid="recon-status-TRANSFER"]')).toBe('Pendiente');
  });

  it('CA2 "Guardar conteo" sends the reported totals in the same PUT and shows the saved state', async () => {
    await create(session());
    await type('#reported-card', '44000');
    await type('#reported-transfer', '50000');

    await click('[data-testid="save-count"]');
    const request = http.expectOne(CASH_COUNT_URL);
    expect(request.request.method).toBe('PUT');
    const body = request.request.body as { counts: unknown[]; cardReported: number; transferReported: number };
    expect(body.counts).toHaveLength(11);
    expect(body.cardReported).toBe(44000);
    expect(body.transferReported).toBe(50000);
    request.flush(
      session({
        reconciliations: [
          recon('TRANSFER', { reported: 50000, difference: 0, result: 'EXACT' }),
          recon('CARD', { reported: 44000, difference: -1000, result: 'SHORT' }),
        ],
      }),
    );
    await flush();

    expect((($('#reported-card')) as HTMLInputElement).value).toBe('44000');
    expect(text('[data-testid="recon-status-CARD"]')).toBe('Faltante');
    expect(text('[data-testid="recon-status-TRANSFER"]')).toBe('Exacto');
  });

  it('CA2 an invalid reported total (negative, text or too many decimals) blocks saving the count', async () => {
    await create(session());

    for (const value of ['-5', 'abc', '10.123']) {
      await type('#reported-transfer', value);
      await click('[data-testid="save-count"]');
      expect(text('[data-testid="error-reported-transfer"]')).toBe(REPORTED_INVALID);
      http.expectNone(CASH_COUNT_URL);
    }
  });

  it('CA3 the close dialog shows expected, reported, difference and status per method, with "Por revisar" on differences', async () => {
    await create(session());
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(
      session({
        countedCash: 100000,
        difference: 0,
        result: 'EXACT',
        reconciliations: [
          recon('TRANSFER', { reported: 50000, difference: 0, result: 'EXACT' }),
          recon('CARD', { reported: 44000, difference: -1000, result: 'SHORT' }),
        ],
      }),
    );
    await flush();

    expect($('app-close-dialog')).not.toBeNull();
    expect(text('[data-testid="close-recon-CARD"]')).toContain('Datáfono');
    expect(text('[data-testid="close-recon-CARD"]')).toContain('45.000');
    expect(text('[data-testid="close-recon-CARD"]')).toContain('44.000');
    expect(text('[data-testid="close-recon-CARD"]')).toContain('Faltante');
    expect(text('[data-testid="close-recon-CARD"]')).toContain('Por revisar');
    expect(text('[data-testid="close-recon-TRANSFER"]')).toContain('Exacto');
    expect($('[data-testid="close-recon-TRANSFER"] [data-testid="close-recon-review"]')).toBeNull();
    // Las diferencias no bloquean el cierre.
    expect($('[data-testid="close-blocked"]')).toBeNull();
    expect(($('[data-testid="confirm-accept"]') as HTMLButtonElement).disabled).toBe(false);
  });

  it('CA3 a method with bills and no reported total blocks the close: the dialog explains it and cannot confirm', async () => {
    await create(session());
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(
      session({
        countedCash: 100000,
        difference: 0,
        result: 'EXACT',
        reconciliations: [recon('TRANSFER', { reported: 50000, difference: 0, result: 'EXACT' }), recon('CARD')],
      }),
    );
    await flush();

    expect(text('[data-testid="close-blocked"]')).toContain('Falta el total reportado de datáfono');
    expect(($('[data-testid="confirm-accept"]') as HTMLButtonElement).disabled).toBe(true);
    http.expectNone(CASH_CLOSE_URL);
  });

  it('CA3 a 409 from the server on close shows its message in a toast and reloads the shift', async () => {
    await create(session());
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(
      session({
        countedCash: 100000,
        difference: 0,
        result: 'EXACT',
        reconciliations: [
          recon('TRANSFER', { reported: 50000, difference: 0, result: 'EXACT' }),
          recon('CARD', { reported: 45000, difference: 0, result: 'EXACT' }),
        ],
      }),
    );
    await flush();
    const error = vi.spyOn(toast, 'error');

    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush(
      { status: 409, detail: 'Registra el total reportado de Datáfono antes de cerrar el turno.' },
      { status: 409, statusText: 'Conflict' },
    );
    await flush();
    http.expectOne(CASH_CURRENT_URL).flush(session());
    await flush();

    expect(error).toHaveBeenCalledWith('Registra el total reportado de Datáfono antes de cerrar el turno.');
    expect($('app-close-dialog')).toBeNull();
  });

  it('CA4 "Ver facturas" lists the bills of the shift for the method with the reference, and hides on demand', async () => {
    await create(session());

    await click('[data-testid="view-bills-TRANSFER"]');
    const request = http.expectOne(
      (r) => r.url === `${CASH_URL}/sessions/5/reconciliations/TRANSFER/bills`,
    );
    request.flush(
      bills([
        BILL,
        { ...BILL, number: 'LC-2026-00006', transferReference: 'TRF-2', tableNumber: 0, accountLabel: 'Ana · Ticket 12' },
      ]),
    );
    await flush();

    const rows = root.querySelectorAll('[data-testid="recon-bill-row"]');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('LC-2026-00007');
    expect(rows[0].textContent).toContain('Mesa 4');
    // HU-39 CA2: una cuenta de cliente muestra nombre y ticket.
    expect(rows[1].textContent).toContain('Ana · Ticket 12');
    expect(rows[0].textContent).toContain('30.000');
    expect(rows[0].querySelector('[data-testid="recon-bill-detail"]')?.textContent).toBe('TRF-20261128-0457');
    expect(text('[data-testid="reconciliation-bills"] h4')).toContain('Transferencia');

    await click('[data-testid="view-bills-TRANSFER"]');
    expect($('[data-testid="reconciliation-bills"]')).toBeNull();
  });

  it('CA4 the datáfono list shows the approval code and a method without bills cannot be opened', async () => {
    await create(session({ reconciliations: [recon('TRANSFER', { billsCount: 0, expected: 0, reported: 0, difference: 0, result: 'EXACT' }), recon('CARD')] }));

    expect(($('[data-testid="view-bills-TRANSFER"]') as HTMLButtonElement).disabled).toBe(true);
    await click('[data-testid="view-bills-CARD"]');
    http
      .expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/CARD/bills`)
      .flush(bills([{ ...BILL, approvalCode: 'AP-845921', transferReference: null }]));
    await flush();

    expect(text('[data-testid="recon-bill-detail"]')).toBe('AP-845921');
  });

  it('CA4 the list is paginated: the next page asks the backend for page 1', async () => {
    await create(session());
    await click('[data-testid="view-bills-CARD"]');
    http
      .expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/CARD/bills`)
      .flush(bills([{ ...BILL, transferReference: null, approvalCode: 'A1' }], { totalElements: 12, totalPages: 2 }));
    await flush();

    await click('[data-testid="pagination-next"]');
    const next = http.expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/CARD/bills`);
    expect(next.request.params.get('page')).toBe('1');
    next.flush(bills([], { page: 1, totalElements: 12, totalPages: 2 }));
    await flush();
  });

  it('CA3 after closing, the closed shift keeps the saved reconciliation with "Por revisar" and its bills', async () => {
    await create(session());
    await click('[data-testid="close-shift"]');
    const ready = session({
      countedCash: 100000,
      difference: 0,
      result: 'EXACT',
      reconciliations: [
        recon('TRANSFER', { reported: 50000, difference: 0, result: 'EXACT' }),
        recon('CARD', { reported: 46000, difference: 1000, result: 'OVER' }),
      ],
    });
    http.expectOne(CASH_COUNT_URL).flush(ready);
    await flush();
    await click('[data-testid="confirm-accept"]');
    http.expectOne(CASH_CLOSE_URL).flush({ ...ready, status: 'CLOSED', closedAt: '2026-11-28T23:00:00Z' });
    await flush();

    expect(text('[data-testid="closed-recon-CARD"]')).toContain('Sobrante');
    expect(text('[data-testid="closed-recon-CARD"]')).toContain('Por revisar');
    expect($('[data-testid="closed-recon-TRANSFER"] [data-testid="closed-recon-review"]')).toBeNull();

    await click('[data-testid="closed-view-bills-CARD"]');
    http
      .expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/CARD/bills`)
      .flush(bills([{ ...BILL, approvalCode: 'A-9', transferReference: null }]));
    await flush();
    expect(text('[data-testid="recon-bill-detail"]')).toBe('A-9');
  });

  it('S1/S14 the count has one reconciliation per bucket: Datáfono, Transferencia, Nequi, Daviplata and Transferencia sin especificar', async () => {
    await create(session({ reconciliations: ALL_BUCKETS }));

    const labels = Array.from(root.querySelectorAll('.recon-row label')).map((l) => l.textContent?.trim());
    expect(labels).toEqual([
      'Reportado datáfono',
      'Reportado transferencias',
      'Reportado Nequi',
      'Reportado Daviplata',
      'Reportado transferencias sin especificar',
    ]);
    expect(text('[data-testid="recon-expected-NEQUI"]')).toContain('50.000');
    expect(text('[data-testid="recon-expected-TRANSFER_LEGACY"]')).toContain('50.000');

    await type('#reported-nequi', '49000');
    expect(text('[data-testid="recon-status-NEQUI"]')).toBe('Faltante');
    await type('#reported-daviplata', '50000');
    expect(text('[data-testid="recon-status-DAVIPLATA"]')).toBe('Exacto');
    await type('#reported-transfer-legacy', '51000');
    expect(text('[data-testid="recon-status-TRANSFER_LEGACY"]')).toBe('Sobrante');
    // Los baldes no se mezclan: la transferencia nueva sigue pendiente.
    expect(text('[data-testid="recon-status-TRANSFER"]')).toBe('Pendiente');
  });

  it('S1/S14 "Guardar conteo" sends the reported total of each bucket in the same PUT', async () => {
    await create(session({ reconciliations: ALL_BUCKETS }));
    await type('#reported-nequi', '49000');
    await type('#reported-daviplata', '50000');
    await type('#reported-transfer-legacy', '51000');
    await type('#reported-transfer', '50000');

    await click('[data-testid="save-count"]');
    const request = http.expectOne(CASH_COUNT_URL);
    const body = request.request.body as Record<string, unknown>;
    expect(body['nequiReported']).toBe(49000);
    expect(body['daviplataReported']).toBe(50000);
    expect(body['legacyTransferReported']).toBe(51000);
    expect(body['transferReported']).toBe(50000);
    expect(body['cardReported']).toBeUndefined();
    request.flush(session({ reconciliations: ALL_BUCKETS }));
    await flush();
  });

  it('S1/S14 an invalid Nequi or historical total blocks saving, with the same message', async () => {
    await create(session({ reconciliations: ALL_BUCKETS }));

    await type('#reported-nequi', 'abc');
    await click('[data-testid="save-count"]');
    expect(text('[data-testid="error-reported-nequi"]')).toBe(REPORTED_INVALID);
    await type('#reported-nequi', '');
    await type('#reported-transfer-legacy', '-1');
    await click('[data-testid="save-count"]');
    expect(text('[data-testid="error-reported-transfer-legacy"]')).toBe(REPORTED_INVALID);
    http.expectNone(CASH_COUNT_URL);
  });

  it('S1/S14 the close dialog names each bucket and blocks listing every pending one', async () => {
    await create(session({ reconciliations: ALL_BUCKETS }));
    await click('[data-testid="close-shift"]');
    http.expectOne(CASH_COUNT_URL).flush(
      session({
        countedCash: 100000,
        difference: 0,
        result: 'EXACT',
        reconciliations: [
          recon('CARD', { reported: 45000, difference: 0, result: 'EXACT' }),
          recon('TRANSFER', { reported: 50000, difference: 0, result: 'EXACT' }),
          recon('NEQUI'),
          recon('DAVIPLATA', { reported: 50000, difference: 0, result: 'EXACT' }),
          recon('TRANSFER', { legacy: true }),
        ],
      }),
    );
    await flush();

    expect(text('[data-testid="close-recon-NEQUI"]')).toContain('Nequi');
    expect(text('[data-testid="close-recon-DAVIPLATA"]')).toContain('Daviplata');
    expect(text('[data-testid="close-recon-TRANSFER"]')).toContain('Transferencia');
    expect(text('[data-testid="close-recon-TRANSFER_LEGACY"]')).toContain('Transferencia sin especificar');
    expect(text('[data-testid="close-blocked"]')).toContain(
      'Falta el total reportado de nequi y transferencia sin especificar',
    );
    expect(($('[data-testid="confirm-accept"]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('S14 the historical transfer bucket lists its own bills with legacy=true', async () => {
    await create(session({ reconciliations: ALL_BUCKETS }));

    await click('[data-testid="view-bills-TRANSFER_LEGACY"]');
    const request = http.expectOne((r) => r.url === `${CASH_URL}/sessions/5/reconciliations/TRANSFER/bills`);
    expect(request.request.params.get('legacy')).toBe('true');
    request.flush(bills([BILL]));
    await flush();

    expect(text('[data-testid="reconciliation-bills"] h4')).toContain('Transferencia sin especificar');
    expect(text('[data-testid="recon-bill-detail"]')).toBe('TRF-20261128-0457');
  });
});
