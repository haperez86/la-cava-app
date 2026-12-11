import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { navItemsFor } from '../../core/layout/nav-items';
import { ToastService } from '../../core/notifications/toast.service';
import { HtmlPrinter } from '../../core/print/print-html';
import { businessToday, formatIsoDate } from '../../shared/dates/business-date';
import { filenameFromDisposition } from '../../shared/files/download-file';
import { Bill } from '../billing/billing.model';
import { billUrl } from '../billing/billing.service';
import { MonthlyReport } from './report.model';
import { CSV_ERROR, ReportsPage, monthLabel, RANGE_ORDER, RANGE_TOO_LONG, RANGE_INCOMPLETE } from './reports-page';
import { EXPORT_URL, MONTHLY_EXCEL_URL, MONTHLY_REPORT_URL } from './reports.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const REPORT: MonthlyReport = {
  period: { month: '2026-11', from: '2026-11-01', to: '2026-11-30' },
  orders: 12,
  consumption: 480000,
  collected: 350000,
  receivable: 130000,
  topProducts: [
    { productId: 1, name: 'Copa de Malbec', units: 20, value: 360000 },
    { productId: 2, name: 'Tabla La Cava', units: 10, value: 580000 },
  ],
  paymentMethods: [
    { paymentMethod: 'CASH', bills: 3, total: 150000 },
    { paymentMethod: 'TRANSFER', bills: 0, total: 0 },
    { paymentMethod: 'CARD', bills: 2, total: 200000 },
  ],
  bills: [
    {
      number: 'LC-2026-00002',
      createdAt: '2026-11-28T15:00:00Z',
      tableNumber: 4,
      accountLabel: 'Mesa 4',
      cashierName: 'Camila Torres',
      paymentMethod: 'CARD',
      total: 200000,
    },
    {
      number: 'LC-2026-00001',
      createdAt: '2026-11-20T15:00:00Z',
      tableNumber: 3,
      accountLabel: 'Ana · Ticket 7',
      cashierName: 'Camila Torres',
      paymentMethod: 'CASH',
      total: 150000,
    },
  ],
};

const BILL = {
  id: 1,
  number: 'LC-2026-00002',
  tableId: 4,
  tableNumber: 4,
  accountLabel: 'Mesa 4',
  paymentMethod: 'CARD',
  approvalCode: 'A-1',
  receivedAmount: null,
  changeAmount: null,
  total: 200000,
  customerName: null,
  customerDoc: null,
  customerEmail: null,
  cashierName: 'Camila Torres',
  createdAt: '2026-11-28T15:00:00Z',
  lines: [{ productId: 2, productName: 'Tabla La Cava', unitPrice: 58000, quantity: 1, subtotal: 58000 }],
  waiterNames: ['Laura Gómez'],
  business: { name: 'LA CAVA', tagline: 'Copas y Tablas', nit: '900', address: 'Calle 1', phone: '300' },
} as Bill;

describe('ReportsPage (LCV-HU-20)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<ReportsPage>;
  let root: HTMLElement;
  let print: ReturnType<typeof vi.fn>;
  let toast: ToastService;

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const all = (selector: string) => Array.from(root.querySelectorAll<HTMLElement>(selector));
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const monthlyRequests = () => http.match((r) => r.url === MONTHLY_REPORT_URL);

  async function flush(): Promise<void> {
    await settle();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function open(body: MonthlyReport = REPORT): Promise<void> {
    fixture = TestBed.createComponent(ReportsPage);
    root = fixture.nativeElement as HTMLElement;
    await flush();
    const first = monthlyRequests();
    expect(first).toHaveLength(1);
    first[0].flush(body);
    await flush();
  }

  async function type(testId: string, value: string): Promise<void> {
    const input = $(`[data-testid="${testId}"]`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await flush();
  }

  beforeEach(() => {
    print = vi.fn().mockResolvedValue(undefined);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: HtmlPrinter, useValue: { print } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => {
    http.match(() => true);
    vi.restoreAllMocks();
  });

  it('F1 2.3 asks for today (from=to=today) by default and shows its totals and detail', async () => {
    fixture = TestBed.createComponent(ReportsPage);
    root = fixture.nativeElement as HTMLElement;
    await flush();
    const [request] = monthlyRequests();
    const today = businessToday();
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('from')).toBe(today);
    expect(request.request.params.get('to')).toBe(today);
    expect(request.request.params.has('month')).toBe(false);
    expect(($('[data-testid="report-from"]') as HTMLInputElement).value).toBe(today);
    expect(($('[data-testid="report-to"]') as HTMLInputElement).value).toBe(today);
    request.flush({ ...REPORT, period: { month: null, from: today, to: today } });
    await flush();

    expect(text('[data-testid="period-label"]')).toBe(formatIsoDate(today));
    expect(text('[data-testid="stat-orders-value"]')).toBe('12');
    expect(all('[data-testid="bill-row"]')).toHaveLength(2);
  });

  it('F1 2.3 "Ver mes completo" shows the month and "Hoy" goes back to today', async () => {
    await open();
    ($('[data-testid="clear-range"]') as HTMLButtonElement).click();
    await flush();
    expect(monthlyRequests()[0].request.params.get('month')).toBe(businessToday().slice(0, 7));
    expect($('[data-testid="clear-range"]')).toBeNull();

    ($('[data-testid="report-today"]') as HTMLButtonElement).click();
    await flush();
    const [request] = monthlyRequests();
    expect(request.request.params.get('from')).toBe(businessToday());
    expect(request.request.params.get('to')).toBe(businessToday());
    expect($('[data-testid="report-today"]')).toBeNull();
  });

  it('F1 2.3 a single-day range from the calendar sends from=to and an inverted one does not query', async () => {
    await open();
    await type('report-from', '2026-11-05');
    monthlyRequests();
    await type('report-to', '2026-11-05');
    const [request] = monthlyRequests();
    expect(request.request.params.get('from')).toBe('2026-11-05');
    expect(request.request.params.get('to')).toBe('2026-11-05');

    await type('report-to', '2026-11-04');
    expect(monthlyRequests()).toHaveLength(0);
    expect(text('[data-testid="range-error"]')).toBe(RANGE_ORDER);
  });

  it('CA1 shows orders, consumption, collected and receivable', async () => {
    fixture = TestBed.createComponent(ReportsPage);
    root = fixture.nativeElement as HTMLElement;
    await flush();
    const [request] = monthlyRequests();
    request.flush(REPORT);
    await flush();

    expect(text('[data-testid="stat-orders-value"]')).toBe('12');
    expect(text('[data-testid="stat-consumption-value"]')).toBe('$ 480.000');
    expect(text('[data-testid="stat-collected-value"]')).toBe('$ 350.000');
    expect(text('[data-testid="stat-receivable-value"]')).toBe('$ 130.000');
  });

  it('CA1 changing the month reloads the report for that month', async () => {
    await open();
    await type('report-month', '2026-10');

    const [request] = monthlyRequests();
    expect(request.request.params.get('month')).toBe('2026-10');
    request.flush({ ...REPORT, period: { ...REPORT.period, month: '2026-10' } });
    await flush();
    expect(text('[data-testid="period-label"]')).toBe('octubre de 2026');
  });

  it('CA1 a free range replaces the month in the request and in the period label', async () => {
    await open();
    await type('report-to', '');
    expect(monthlyRequests()).toHaveLength(0);
    await type('report-from', '2026-11-10');
    expect(monthlyRequests()).toHaveLength(0);
    expect(text('[data-testid="range-error"]')).toBe(RANGE_INCOMPLETE);

    await type('report-to', '2026-11-20');
    const [request] = monthlyRequests();
    expect(request.request.params.get('from')).toBe('2026-11-10');
    expect(request.request.params.get('to')).toBe('2026-11-20');
    expect(request.request.params.has('month')).toBe(false);
    request.flush({ ...REPORT, period: { month: null, from: '2026-11-10', to: '2026-11-20' } });
    await flush();
    expect(text('[data-testid="period-label"]')).toBe('10/11/2026 – 20/11/2026');

    ($('[data-testid="clear-range"]') as HTMLButtonElement).click();
    await flush();
    expect(monthlyRequests()[0].request.params.get('month')).toBe(businessToday().slice(0, 7));
  });

  it('CA1 an inverted or longer-than-366-days range shows its error and does not call the API', async () => {
    await open();
    await type('report-from', '2026-11-20');
    await type('report-to', '2026-11-10');
    expect(text('[data-testid="range-error"]')).toBe(RANGE_ORDER);

    await type('report-from', '2026-01-01');
    monthlyRequests(); // 2026-01-01 → 2026-11-10 sí es válido: se descarta esa petición intermedia.
    await type('report-to', '2027-01-02');
    expect(text('[data-testid="range-error"]')).toBe(RANGE_TOO_LONG);
    expect(monthlyRequests()).toHaveLength(0);
    expect(($('[data-testid="export-excel"]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('CA1 the ranking shows position, product, units and value, and says so when there are no sales', async () => {
    await open();
    const rows = all('[data-testid="top-row"]');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Copa de Malbec');
    expect(rows[0].querySelector('[data-testid="top-units"]')?.textContent).toBe('20');
    expect(rows[0].textContent).toContain('$ 360.000');
    expect(rows[1].textContent).toContain('Tabla La Cava');
    expect(rows[0].textContent).toContain('67%');

    await type('report-month', '2026-09');
    monthlyRequests()[0].flush({ ...REPORT, topProducts: [], bills: [] });
    await flush();
    expect(text('[data-testid="no-top"]')).toBe('No hay ventas en este periodo.');
    expect(text('[data-testid="no-bills"]')).toBe('No hay cuentas facturadas en este periodo.');
  });

  it('CA1 payment methods show the three methods with their bill count and total', async () => {
    await open();
    const rows = all('[data-testid="payment-row"]');
    expect(rows).toHaveLength(3);
    expect(rows[0].textContent).toContain('Efectivo');
    expect(rows[0].textContent).toContain('3 factura(s)');
    expect(rows[0].textContent).toContain('$ 150.000');
    expect(rows[1].textContent).toContain('Transferencia');
    expect(rows[1].textContent).toContain('$ 0');
    expect(rows[2].textContent).toContain('Datáfono');
    expect(rows[2].textContent).toContain('$ 200.000');
  });

  it('S1/S14 payment methods show Nequi, Daviplata and the historical transfers in their own rows', async () => {
    await open({
      ...REPORT,
      paymentMethods: [
        { paymentMethod: 'CASH', bills: 1, total: 10000 },
        { paymentMethod: 'TRANSFER', bills: 1, total: 20000 },
        { paymentMethod: 'CARD', bills: 0, total: 0 },
        { paymentMethod: 'NEQUI', bills: 2, total: 30000 },
        { paymentMethod: 'DAVIPLATA', bills: 3, total: 40000 },
        { paymentMethod: 'TRANSFER', legacyTransfer: true, bills: 4, total: 50000 },
      ],
      bills: [{ ...REPORT.bills[0], paymentMethod: 'TRANSFER', legacyTransfer: true }, REPORT.bills[1]],
    });

    const rows = all('[data-testid="payment-row"]');
    expect(rows).toHaveLength(6);
    const names = rows.map((row) => row.querySelector('span')?.firstChild?.textContent?.trim());
    expect(names).toEqual([
      'Efectivo',
      'Transferencia',
      'Datáfono',
      'Nequi',
      'Daviplata',
      'Transferencia sin especificar',
    ]);
    expect(rows[3].textContent).toContain('2 factura(s)');
    expect(rows[3].textContent).toContain('$ 30.000');
    expect(rows[5].textContent).toContain('$ 50.000');
    expect(all('[data-testid="bill-row"]')[0].textContent).toContain('Transferencia sin especificar');
  });

  it('CA2 the account detail lists each bill with its "Reimprimir" button, newest first', async () => {
    await open();
    const rows = all('[data-testid="bill-row"]');
    expect(rows).toHaveLength(2);
    expect(rows[0].querySelector('[data-testid="bill-number"]')?.textContent?.trim()).toBe('LC-2026-00002');
    expect(rows[0].textContent).toContain('Mesa 4');
    expect(rows[0].textContent).toContain('Camila Torres');
    expect(rows[0].textContent).toContain('Datáfono');
    expect(rows[0].textContent).toContain('$ 200.000');
    expect(rows[1].querySelector('[data-testid="bill-number"]')?.textContent?.trim()).toBe('LC-2026-00001');
    // HU-39 CA2: la cuenta de cliente se lista por nombre y ticket, no como "Mesa 0".
    expect(rows[1].textContent).toContain('Ana · Ticket 7');
    expect(rows[1].textContent).not.toContain('Mesa 3');
    expect(rows.every((row) => row.querySelector('[data-testid="reprint-bill"]')?.textContent?.trim() === 'Reimprimir')).toBe(
      true,
    );
    expect(text('[data-testid="bills-count"]')).toBe('2 factura(s)');
  });

  it('CA2 "Reimprimir" fetches the full bill and prints the 80 mm ticket', async () => {
    await open();
    (all('[data-testid="reprint-bill"]')[0] as HTMLButtonElement).click();
    await flush();
    http.expectOne(billUrl('LC-2026-00002')).flush(BILL);
    await flush();

    expect(print).toHaveBeenCalledTimes(1);
    const html = print.mock.calls[0][0] as string;
    expect(html).toContain('LC-2026-00002');
    expect(html).toContain('Tabla La Cava');
    expect(html).toContain('size:80mm');
  });

  it('CA2 a failing reprint shows a toast and keeps the page', async () => {
    const error = vi.spyOn(toast, 'error');
    await open();
    (all('[data-testid="reprint-bill"]')[0] as HTMLButtonElement).click();
    await flush();
    http.expectOne(billUrl('LC-2026-00002')).flush({ detail: 'Factura no encontrada.' }, { status: 404, statusText: 'x' });
    await flush();

    expect(error).toHaveBeenCalledWith('Factura no encontrada.');
    expect(print).not.toHaveBeenCalled();
    expect(all('[data-testid="bill-row"]')).toHaveLength(2);
  });

  it('CA3 "Exportar Excel" downloads the blob with the name from Content-Disposition', async () => {
    const createUrl = vi.fn().mockReturnValue('blob:excel');
    const revokeUrl = vi.fn();
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: createUrl, revokeObjectURL: revokeUrl }));
    let downloaded = '';
    let href = '';
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      downloaded = this.download;
      href = this.href;
    });
    await open();

    ($('[data-testid="export-excel"]') as HTMLButtonElement).click();
    await flush();
    const request: TestRequest = http.expectOne((r) => r.url === MONTHLY_EXCEL_URL);
    expect(request.request.method).toBe('GET');
    expect(request.request.responseType).toBe('blob');
    expect(request.request.params.get('from')).toBe(businessToday());
    expect(request.request.params.get('to')).toBe(businessToday());
    expect(request.request.params.has('month')).toBe(false);
    const blob = new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    request.flush(blob, { headers: { 'Content-Disposition': 'attachment; filename="informe-la-cava-2026-11.xlsx"' } });
    await flush();

    expect(createUrl).toHaveBeenCalledWith(expect.any(Blob));
    expect(downloaded).toBe('informe-la-cava-2026-11.xlsx');
    expect(href).toBe('blob:excel');
    expect(revokeUrl).toHaveBeenCalledWith('blob:excel');
  });

  it('CA3 a failing export shows a toast with the backend message', async () => {
    const error = vi.spyOn(toast, 'error');
    await open();
    ($('[data-testid="export-excel"]') as HTMLButtonElement).click();
    await flush();
    http.expectOne((r) => r.url === MONTHLY_EXCEL_URL).flush(new Blob(['x']), { status: 500, statusText: 'x' });
    await flush();

    expect(error).toHaveBeenCalledWith('No se pudo exportar el Excel.');
  });

  it('HU-26 CA1/CA2 the four CSV buttons download each file with the selected month and the Content-Disposition name', async () => {
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn().mockReturnValue('blob:csv'), revokeObjectURL: vi.fn() }));
    const downloads: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      downloads.push(this.download);
    });
    await open();
    const kinds = ['sales', 'inventory', 'movements', 'cash'];
    expect(kinds.map((k) => text(`[data-testid="export-csv-${k}"]`))).toEqual([
      'Exportar ventas (CSV)',
      'Exportar inventario (CSV)',
      'Exportar movimientos (CSV)',
      'Exportar caja (CSV)',
    ]);

    for (const kind of kinds) {
      ($(`[data-testid="export-csv-${kind}"]`) as HTMLButtonElement).click();
      await flush();
      const request = http.expectOne((r) => r.url === `${EXPORT_URL}/${kind}.csv`);
      expect(request.request.responseType).toBe('blob');
      // El inventario es una foto del momento: no lleva periodo.
      expect(request.request.params.get('from')).toBe(kind === 'inventory' ? null : businessToday());
      expect(request.request.params.get('to')).toBe(kind === 'inventory' ? null : businessToday());
      expect(request.request.params.get('month')).toBeNull();
      request.flush(new Blob(['x']), { headers: { 'Content-Disposition': `attachment; filename="${kind}-x.csv"` } });
      await flush();
    }
    expect(downloads).toEqual(['sales-x.csv', 'inventory-x.csv', 'movements-x.csv', 'cash-x.csv']);
  });

  it('HU-26 CA1 the CSV buttons use the free range when one is selected and are disabled when it is invalid', async () => {
    await open();
    await type('report-from', '2026-11-10');
    await type('report-to', '2026-11-20');
    monthlyRequests();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn().mockReturnValue('blob:csv'), revokeObjectURL: vi.fn() }));

    ($('[data-testid="export-csv-cash"]') as HTMLButtonElement).click();
    await flush();
    const request = http.expectOne((r) => r.url === `${EXPORT_URL}/cash.csv`);
    expect(request.request.params.get('from')).toBe('2026-11-10');
    expect(request.request.params.get('to')).toBe('2026-11-20');
    expect(request.request.params.get('month')).toBeNull();
    request.flush(new Blob(['x']));
    await flush();

    await type('report-to', '2026-11-01');
    expect(($('[data-testid="export-csv-sales"]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('HU-26 a failing CSV export shows a toast', async () => {
    const error = vi.spyOn(toast, 'error');
    await open();
    ($('[data-testid="export-csv-sales"]') as HTMLButtonElement).click();
    await flush();
    http.expectOne((r) => r.url === `${EXPORT_URL}/sales.csv`).flush(new Blob(['x']), { status: 500, statusText: 'x' });
    await flush();

    expect(error).toHaveBeenCalledWith(CSV_ERROR);
  });

  it('CA1 a failing report shows the backend message', async () => {
    fixture = TestBed.createComponent(ReportsPage);
    root = fixture.nativeElement as HTMLElement;
    await flush();
    monthlyRequests()[0].flush({ detail: 'El mes debe tener el formato AAAA-MM.' }, { status: 400, statusText: 'x' });
    await flush();

    expect(text('[data-testid="report-error"]')).toBe('El mes debe tener el formato AAAA-MM.');
  });
});

describe('helpers (LCV-HU-20)', () => {
  it('CA3 filenameFromDisposition reads quoted, bare and missing names', () => {
    expect(filenameFromDisposition('attachment; filename="informe-la-cava-2026-11.xlsx"', 'x')).toBe(
      'informe-la-cava-2026-11.xlsx',
    );
    expect(filenameFromDisposition('attachment; filename=informe.xlsx', 'x')).toBe('informe.xlsx');
    expect(filenameFromDisposition(null, 'respaldo.xlsx')).toBe('respaldo.xlsx');
  });

  it('CA1 monthLabel names the month in Spanish', () => {
    expect(monthLabel('2026-11')).toBe('noviembre de 2026');
    expect(monthLabel('2026-01')).toBe('enero de 2026');
  });
});

describe('/informes route (LCV-HU-20, D25)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.match(() => true);
    localStorage.clear();
  });

  it('CA1 ADMIN opens Informes and the navigation lists it only for ADMIN', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/informes');
    harness.detectChanges();

    expect(harness.fixture.debugElement.query((el) => el.componentInstance instanceof ReportsPage)).not.toBeNull();
    expect(TestBed.inject(Router).url).toBe('/informes');
    expect(navItemsFor('ADMIN').some((i) => i.path === 'informes')).toBe(true);
    for (const role of ['CASHIER', 'WAITER', 'KITCHEN'] as Role[]) {
      expect(navItemsFor(role).some((i) => i.path === 'informes')).toBe(false);
    }
  });

  it.each<[Role, string]>([
    ['CASHIER', '/dashboard'],
    ['WAITER', '/mesas'],
    ['KITCHEN', '/preparacion'],
  ])('CA1 %s is redirected from /informes to %s', async (role, home) => {
    storeTestSession(role);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/informes');

    expect(TestBed.inject(Router).url).toBe(home);
  });
});
