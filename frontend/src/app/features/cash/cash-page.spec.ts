import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { fakeSseClient } from '../../core/notifications/testing';
import { BillSummary, OpenAccount } from '../billing/billing.model';
import { BILLS_URL, OPEN_ACCOUNTS_URL } from '../billing/billing.service';
import { TableAccountResponse } from '../tables/tables.model';
import { tableAccountUrl } from '../tables/tables.service';
import { CashSession } from './cash.model';
import { CASH_CURRENT_URL } from './cash.service';
import { CashPage } from './cash-page';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const SESSION = {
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
} as CashSession;

function account(tableId: number, tableNumber: number, total: number): OpenAccount {
  return { tableId, tableNumber, items: [], total, orderCount: 1, undeliveredOrders: 0 };
}

function bill(number: string, total: number, overrides: Partial<BillSummary> = {}): BillSummary {
  return {
    number,
    tableNumber: 3,
    accountLabel: 'Mesa 3',
    paymentMethod: 'CASH',
    total,
    cashierName: 'Camila Torres',
    customerName: null,
    createdAt: '2026-11-28T15:30:00Z',
    ...overrides,
  };
}

describe('CashPage "Caja" (LCV-HU-33)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<CashPage>;
  let root: HTMLElement;

  async function create(
    role: Role,
    current: CashSession | null,
    accounts: OpenAccount[] = [],
    bills: BillSummary[] = [],
  ): Promise<void> {
    localStorage.clear();
    storeTestSession(role);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), fakeSseClient().provider],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CashPage);
    root = fixture.nativeElement as HTMLElement;
    http
      .expectOne(CASH_CURRENT_URL)
      .flush(current, current ? { status: 200, statusText: 'OK' } : { status: 204, statusText: 'No Content' });
    http.expectOne(OPEN_ACCOUNTS_URL).flush(accounts);
    await settle();
    await fixture.whenStable();
    http.expectOne((r) => r.url === BILLS_URL).flush(bills);
    await settle();
    await fixture.whenStable();
  }

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it.each<Role>(['ADMIN', 'CASHIER'])('CA1 %s sees accounts and today bills but no shift, movements, count or close', async (role) => {
    await create(role, SESSION, [account(7, 3, 1000)]);

    expect(text('h2')).toBe('Caja y cuentas');
    expect($('app-open-accounts')).not.toBeNull();
    expect($('app-issued-bills')).not.toBeNull();
    expect($('[data-testid="cash-status"]')).toBeNull();
    expect($('#cash-opening')).toBeNull();
    expect($('[data-testid="new-movement"]')).toBeNull();
    expect($('app-cash-count')).toBeNull();
    expect($('[data-testid="close-shift"]')).toBeNull();
  });

  it('CA2 shows the cards Cuentas abiertas, Total por cobrar, Facturas hoy and Cobrado hoy in that order', async () => {
    await create(
      'CASHIER',
      SESSION,
      [account(7, 3, 112000), account(8, 4, 50000)],
      [bill('LC-2026-00001', 30000), bill('LC-2026-00002', 20000, { paymentMethod: 'CARD' }), bill('LC-2026-00003', 10000)],
    );

    const labels = Array.from(root.querySelectorAll('.stats .stat-label')).map((l) => l.textContent?.trim());
    expect(labels).toEqual(['Cuentas abiertas', 'Total por cobrar', 'Facturas hoy', 'Cobrado hoy']);
    expect(text('[data-testid="stat-open-accounts"]')).toBe('2');
    expect(text('[data-testid="stat-receivable"]')).toContain('162.000');
    expect(text('[data-testid="stat-bills"]')).toBe('3');
    expect(text('[data-testid="stat-collected"]')).toContain('60.000');
  });

  it('F1 2.2 the cards Facturas hoy / Cobrado hoy keep showing today when another range is queried', async () => {
    await create('CASHIER', SESSION, [], [bill('LC-2026-00001', 30000), bill('LC-2026-00002', 20000)]);
    expect(text('[data-testid="stat-bills"]')).toBe('2');

    const from = $('[data-testid="bills-from"]') as HTMLInputElement;
    from.value = '2026-01-01';
    from.dispatchEvent(new Event('change'));
    await settle();
    await fixture.whenStable();
    const ranged = http.expectOne((r) => r.url === BILLS_URL && r.params.get('from') === '2026-01-01');
    ranged.flush([bill('LC-OLD-1', 1000), bill('LC-OLD-2', 2000), bill('LC-OLD-3', 3000), bill('LC-OLD-4', 4000)]);
    await settle();
    await fixture.whenStable();
    http.expectOne((r) => r.url === BILLS_URL && !r.params.has('from')).flush([bill('LC-2026-00001', 30000), bill('LC-2026-00002', 20000)]);
    await settle();
    await fixture.whenStable();

    expect(root.querySelectorAll('app-issued-bills [data-testid="bill-row"]')).toHaveLength(4);
    expect(text('[data-testid="stat-bills"]')).toBe('2');
    expect(text('[data-testid="stat-collected"]')).toContain('50.000');
  });

  it('LCV-HU-37 CA4 lists customer tabs as "Nombre · Ticket N" and fixed tables as "Mesa N"', async () => {
    await create('CASHIER', SESSION, [
      account(7, 3, 54000),
      { ...account(21, 0, 30000), customerName: 'Laura Gómez', ticketNumber: 5 },
    ]);

    const names = Array.from(root.querySelectorAll('[data-testid="account-name"]')).map((h) => h.textContent?.trim());
    expect(names).toEqual(['Mesa 3', 'Laura Gómez · Ticket 5']);
  });

  it('LCV-HU-37 CA4 the account detail and the payment title use "Nombre · Ticket N" for a customer tab', async () => {
    await create('CASHIER', SESSION, [{ ...account(21, 0, 30000), customerName: 'Laura Gómez', ticketNumber: 5 }]);

    ($('[data-testid="account-detail"]') as HTMLButtonElement).click();
    await settle();
    const response: TableAccountResponse = { id: 21, number: 0, account: { orders: [], total: 0 } };
    http.expectOne(tableAccountUrl(21)).flush(response);
    await settle();
    await fixture.whenStable();

    expect(text('#account-title')).toBe('Laura Gómez · Ticket 5');
    expect(text('[data-testid="account-dialog"] .eyebrow')).toBe('Detalle de consumo · Cuenta');
  });

  it('CA2 each account has "Ver detalle completo" and "Cobrar cuenta"; the detail opens the table account', async () => {
    await create('ADMIN', SESSION, [account(7, 3, 54000)]);

    const detail = $('[data-testid="account-detail"]') as HTMLButtonElement;
    expect(detail.textContent?.trim()).toBe('Ver detalle completo');
    expect($('[data-testid="pay-account"]')?.textContent?.trim()).toBe('Cobrar cuenta');

    detail.click();
    await settle();
    const response: TableAccountResponse = { id: 7, number: 3, account: { orders: [], total: 0 } };
    http.expectOne(tableAccountUrl(7)).flush(response);
    await settle();
    await fixture.whenStable();

    expect($('app-table-account-dialog')).not.toBeNull();
    expect(text('#account-title')).toBe('Mesa 3');
  });

  it('CA3 "Facturas emitidas hoy" is a table with Número, Hora, Cuenta, Cliente, Medio de pago, Total and Imprimir', async () => {
    await create('CASHIER', SESSION, [], [
      bill('LC-2026-00001', 112000, { customerName: 'Ana Pérez', paymentMethod: 'CARD' }),
      bill('LC-2026-00002', 50000),
    ]);

    expect(text('#issued-bills-title')).toBe('Facturas emitidas hoy');
    const headers = Array.from(root.querySelectorAll('app-issued-bills thead th')).map((th) => th.textContent?.trim());
    expect(headers).toEqual(['Número', 'Hora', 'Cuenta', 'Cliente', 'Medio de pago', 'Total', 'Imprimir']);
    const rows = Array.from(root.querySelectorAll('app-issued-bills tbody tr'));
    expect(rows).toHaveLength(2);
    const cells = Array.from(rows[0].querySelectorAll('td')).map((td) => td.textContent?.replace(/\s+/g, ' ').trim());
    expect(cells[0]).toBe('LC-2026-00001');
    expect(cells[1]).toBe('10:30');
    expect(cells[2]).toBe('Mesa 3');
    expect(cells[3]).toBe('Ana Pérez');
    expect(cells[4]).toBe('Datáfono');
    expect(cells[5]).toContain('112.000');
    expect(cells[6]).toBe('Imprimir');
    expect(rows[1].querySelectorAll('td')[3].textContent?.trim()).toBe('Consumidor final');
  });

  it('CA1 (D52) without a shift the cashier sees the closed notice and no link to Arqueo', async () => {
    await create('CASHIER', null, [account(7, 3, 1000)]);

    expect(text('[data-testid="shift-required"]')).toContain(
      'La caja está cerrada. El Administrador debe abrirla para cobrar.',
    );
    expect($('[data-testid="go-open-shift"]')).toBeNull();
    expect(($('[data-testid="pay-account"]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('CA1 (D52) without a shift the Administrator gets a link to /arqueo', async () => {
    await create('ADMIN', null, [account(7, 3, 1000)]);

    expect(text('[data-testid="shift-required"]')).toContain('La caja no está abierta');
    expect($('[data-testid="go-open-shift"]')?.getAttribute('href')).toBe('/arqueo');
  });

  it('CA1 with the shift open there is no notice and the account can be charged', async () => {
    await create('CASHIER', SESSION, [account(7, 3, 1000)]);

    expect($('[data-testid="shift-required"]')).toBeNull();
    expect(($('[data-testid="pay-account"]') as HTMLButtonElement).disabled).toBe(false);
  });
});

describe('/caja route (LCV-HU-16, HU-33)', () => {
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

  it.each<Role>(['ADMIN', 'CASHIER'])('CA1 %s opens Caja', async (role) => {
    storeTestSession(role);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/caja');
    harness.detectChanges();

    expect(harness.fixture.debugElement.query((el) => el.componentInstance instanceof CashPage)).not.toBeNull();
    expect(TestBed.inject(Router).url).toBe('/caja');
  });

  it.each<[Role, string]>([
    ['WAITER', '/mesas'],
    ['KITCHEN', '/preparacion'],
  ])('CA1 %s is redirected to %s', async (role, home) => {
    storeTestSession(role);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/caja');

    expect(TestBed.inject(Router).url).toBe(home);
  });
});
