import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { fakeSseClient } from '../../core/notifications/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { businessToday, formatIsoDate } from '../../shared/dates/business-date';
import { HtmlPrinter } from '../../core/print/print-html';
import { NOT_ELECTRONIC_LEGEND, billHtml } from './bill-ticket';
import { Bill, BillSummary } from './billing.model';
import { BILLS_URL, BillingService, billUrl } from './billing.service';
import { IssuedBills, NO_BILLS_TODAY } from './issued-bills';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const BILL: Bill = {
  id: 1,
  number: 'LC-2026-00001',
  tableId: 7,
  tableNumber: 3,
  accountLabel: 'Mesa 3',
  paymentMethod: 'CASH',
  approvalCode: null,
  receivedAmount: 120000,
  changeAmount: 8000,
  total: 112000,
  customerName: null,
  customerDoc: null,
  customerEmail: null,
  cashierName: 'Camila Torres',
  createdAt: '2026-11-28T15:00:00Z',
  lines: [
    { productId: 1, productName: 'Copa de vino tinto', unitPrice: 18000, quantity: 3, subtotal: 54000 },
    { productId: 2, productName: 'Tabla La Cava', unitPrice: 58000, quantity: 1, subtotal: 58000 },
  ],
  waiterNames: ['Laura Gómez', 'Andrés Rojas'],
  business: {
    name: 'LA CAVA',
    tagline: 'Copas y Tablas',
    nit: '900.000.000-0 (demo)',
    address: 'Calle 1 # 2-3',
    phone: '300 000 0000',
  },
};

const SUMMARY: BillSummary = {
  number: 'LC-2026-00001',
  tableNumber: 3,
  accountLabel: 'Mesa 3',
  paymentMethod: 'CASH',
  total: 112000,
  cashierName: 'Camila Torres',
  customerName: null,
  createdAt: '2026-11-28T15:00:00Z',
};

describe('BillingService (LCV-HU-18)', () => {
  it('CA3 billsToday() uses GET /billing/bills and bill() GET /billing/bills/{number}', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const service = TestBed.inject(BillingService);

    const list = service.billsToday();
    const listRequest = http.expectOne(BILLS_URL);
    expect(listRequest.request.method).toBe('GET');
    listRequest.flush([SUMMARY]);
    expect(await list).toEqual([SUMMARY]);

    const detail = service.bill('LC-2026-00001');
    http.expectOne('/api/v1/billing/bills/LC-2026-00001').flush(BILL);
    expect((await detail).number).toBe('LC-2026-00001');
    http.verify();
  });
});

describe('billHtml (LCV-HU-18 CA2, spec §7)', () => {
  it('CA2 contains every field of spec §7 for a cash payment', () => {
    const out = billHtml({
      ...BILL,
      customerName: 'Ana Pérez',
      customerDoc: '123456',
      customerEmail: 'ana@correo.co',
    });

    // Datos del negocio.
    for (const part of ['LA CAVA', 'Copas y Tablas', '900.000.000-0 (demo)', 'Calle 1 # 2-3', '300 000 0000']) {
      expect(out).toContain(part);
    }
    // Número, fecha (hora de Bogotá), mesa, meseros y cajero.
    expect(out).toContain('LC-2026-00001');
    expect(out).toContain('28/11/2026 10:00');
    expect(out).toContain('Mesa: <b>3</b>');
    expect(out).toContain('Laura Gómez, Andrés Rojas');
    expect(out).toContain('Cajero: Camila Torres');
    // Cliente.
    expect(out).toContain('Cliente: Ana Pérez');
    expect(out).toContain('CC/NIT: 123456');
    expect(out).toContain('Correo: ana@correo.co');
    // Ítems consolidados: cantidad, precio unitario y valor; total.
    expect(out).toContain('Copa de vino tinto');
    expect(out).toContain('<b>3</b>');
    expect(out).toContain('18.000');
    expect(out).toContain('54.000');
    expect(out).toContain('Tabla La Cava');
    expect(out).toContain('TOTAL');
    expect(out).toContain('112.000');
    // Medio de pago, recibido y vueltas; leyenda no electrónica.
    expect(out).toContain('Medio de pago: Efectivo');
    expect(out).toContain('Recibido: ');
    expect(out).toContain('120.000');
    expect(out).toContain('Vueltas: ');
    expect(out).toContain('8.000');
    expect(out).toContain(NOT_ELECTRONIC_LEGEND);
    expect(NOT_ELECTRONIC_LEGEND).toContain('no electrónico');
    // Tirilla de 80 mm.
    expect(out).toContain('size:80mm');
  });

  it('HU-39 CA1 the ticket of a customer account prints "Cuenta: Nombre · Ticket N" instead of the table; a table keeps "Mesa: N"', () => {
    const tab = billHtml({ ...BILL, tableNumber: 0, accountLabel: 'Ana Pérez · Ticket 12' });

    expect(tab).toContain('Cuenta: <b>Ana Pérez · Ticket 12</b>');
    expect(tab.split('Cliente:')).toHaveLength(2);
    expect(tab).not.toContain('Mesa: <b>0</b>');
    expect(billHtml(BILL)).toContain('Mesa: <b>3</b>');
  });

  it('CA2 a card payment shows the approval and no received/change; transfer shows neither', () => {
    const card = billHtml({
      ...BILL,
      paymentMethod: 'CARD',
      approvalCode: 'A-77',
      receivedAmount: null,
      changeAmount: null,
    });
    expect(card).toContain('Medio de pago: Datáfono');
    expect(card).toContain('Aprobación datáfono: A-77');
    expect(card).not.toContain('Recibido');
    expect(card).not.toContain('Vueltas');

    const transfer = billHtml({ ...BILL, paymentMethod: 'TRANSFER', receivedAmount: null, changeAmount: null });
    expect(transfer).toContain('Medio de pago: Transferencia');
    expect(transfer).not.toContain('Aprobación');
    expect(transfer).not.toContain('Recibido');
    expect(transfer).toContain('Consumidor final');
  });

  it('CA2 escapes user text so it cannot inject markup', () => {
    const out = billHtml({
      ...BILL,
      customerName: '<img src=x onerror=alert(1)>',
      waiterNames: ['<b>Laura</b>'],
      lines: [{ productId: 1, productName: '<script>alert(1)</script>', unitPrice: 1000, quantity: 1, subtotal: 1000 }],
      business: { ...BILL.business, name: 'A & B' },
    });

    expect(out).not.toContain('<script>');
    expect(out).not.toContain('<img');
    expect(out).toContain('&lt;script&gt;');
    expect(out).toContain('&lt;img src=x onerror=alert(1)&gt;');
    expect(out).toContain('&lt;b&gt;Laura&lt;/b&gt;');
    expect(out).toContain('A &amp; B');
  });
});

describe('IssuedBills (LCV-HU-18 CA3)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<IssuedBills>;
  let root: HTMLElement;
  let toast: ToastService;
  let print: ReturnType<typeof vi.fn>;

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  async function flush(): Promise<void> {
    await settle();
    await fixture.whenStable();
  }

  async function create(bills: BillSummary[]): Promise<void> {
    fixture = TestBed.createComponent(IssuedBills);
    root = fixture.nativeElement as HTMLElement;
    await flush();
    const request = http.expectOne((r) => r.url === BILLS_URL);
    expect(request.request.params.get('from')).toBe(businessToday());
    expect(request.request.params.get('to')).toBe(businessToday());
    request.flush(bills);
    await flush();
  }

  async function setDate(testId: string, value: string): Promise<void> {
    const input = $(`[data-testid="${testId}"]`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('change'));
    await flush();
  }

  beforeEach(() => {
    print = vi.fn().mockResolvedValue(undefined);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        fakeSseClient().provider,
        { provide: HtmlPrinter, useValue: { print } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => http.verify());

  it('S15 the print column does not compress (col-actions on a fit-actions table inside a scroll wrapper)', async () => {
    await create([SUMMARY]);

    expect($('.table-wrap table.fit-actions')).not.toBeNull();
    expect($('[data-testid="bill-row"] td.col-actions [data-testid="reprint-bill"]')).not.toBeNull();
    expect($('thead th.col-actions')).not.toBeNull();
  });

  it('CA3 lists "Facturas emitidas hoy" as a table with number, time, table, customer, method and total', async () => {
    await create([SUMMARY, { ...SUMMARY, number: 'LC-2026-00002', paymentMethod: 'CARD', total: 50000, customerName: 'Ana Pérez' }]);

    expect(text('#issued-bills-title')).toBe('Facturas emitidas hoy');
    const rows = Array.from(root.querySelectorAll('[data-testid="bill-row"]'));
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('LC-2026-00001');
    expect(rows[0].textContent).toContain('Mesa 3');
    expect(rows[0].textContent).toContain('Efectivo');
    expect(rows[0].textContent).toContain('112.000');
    expect(rows[0].textContent).toContain('Consumidor final');
    expect(rows[1].textContent).toContain('Datáfono');
    expect(rows[1].textContent).toContain('Ana Pérez');
  });

  it('S1/S14 the method column names Nequi, Daviplata, Transferencia and Transferencia sin especificar', async () => {
    await create([
      { ...SUMMARY, number: 'LC-1', paymentMethod: 'NEQUI' },
      { ...SUMMARY, number: 'LC-2', paymentMethod: 'DAVIPLATA' },
      { ...SUMMARY, number: 'LC-3', paymentMethod: 'TRANSFER', legacyTransfer: false },
      { ...SUMMARY, number: 'LC-4', paymentMethod: 'TRANSFER', legacyTransfer: true },
    ]);

    const methods = Array.from(root.querySelectorAll('[data-testid="bill-row"]')).map(
      (row) => row.querySelectorAll('td')[4].textContent?.trim(),
    );
    expect(methods).toEqual(['Nequi', 'Daviplata', 'Transferencia', 'Transferencia sin especificar']);
  });

  it('HU-39 CA2 the "Cuenta" column shows "Nombre · Ticket N" for customer accounts and "Mesa N" for tables', async () => {
    await create([SUMMARY, { ...SUMMARY, number: 'LC-2026-00002', tableNumber: 0, accountLabel: 'Ana · Ticket 12' }]);

    expect(Array.from(root.querySelectorAll('th')).map((th) => th.textContent?.trim())).toContain('Cuenta');
    const rows = Array.from(root.querySelectorAll('[data-testid="bill-row"]'));
    expect(rows[0].textContent).toContain('Mesa 3');
    expect(rows[1].textContent).toContain('Ana · Ticket 12');
    expect(rows[1].textContent).not.toContain('Mesa 0');
  });

  it('F1 2.2 on entry asks for from=to=today and the inputs show today', async () => {
    await create([SUMMARY]);

    expect(($('[data-testid="bills-from"]') as HTMLInputElement).value).toBe(businessToday());
    expect(($('[data-testid="bills-to"]') as HTMLInputElement).value).toBe(businessToday());
  });

  it('F1 2.2 changing the range reloads with from/to, retitles the list and keeps the cards on today', async () => {
    const emitted: number[] = [];
    await create([SUMMARY]);
    fixture.componentInstance.billsChange.subscribe((b) => emitted.push(b.length));

    await setDate('bills-from', '2026-11-01');
    const ranged = http.expectOne((r) => r.url === BILLS_URL);
    expect(ranged.request.params.get('from')).toBe('2026-11-01');
    expect(ranged.request.params.get('to')).toBe(businessToday());
    ranged.flush([SUMMARY, { ...SUMMARY, number: 'LC-2026-00009' }]);
    await flush();
    expect(text('#issued-bills-title')).toBe(
      `Facturas emitidas del 01/11/2026 al ${formatIsoDate(businessToday())}`,
    );
    expect(root.querySelectorAll('[data-testid="bill-row"]')).toHaveLength(2);

    // El rango no es hoy: las tarjetas reciben las facturas de hoy (petición sin parámetros), no las del rango.
    const todays = http.expectOne((r) => r.url === BILLS_URL);
    expect(todays.request.params.keys()).toEqual([]);
    todays.flush([SUMMARY]);
    await flush();
    expect(emitted).toEqual([1]);

    await setDate('bills-to', '2026-11-01');
    http.expectOne((r) => r.url === BILLS_URL && r.params.get('to') === '2026-11-01').flush([SUMMARY]);
    await flush();
    expect(text('#issued-bills-title')).toBe('Facturas emitidas el 01/11/2026');
    http.expectOne((r) => r.url === BILLS_URL && !r.params.has('from')).flush([SUMMARY, SUMMARY]);
    await flush();
    expect(emitted).toEqual([1, 2]);
  });

  it('F1 2.2 an inverted or incomplete range shows the error and does not query; "Hoy" restores today', async () => {
    await create([SUMMARY]);

    await setDate('bills-from', '2999-01-01');
    http.expectNone((r) => r.url === BILLS_URL);
    expect(text('[data-testid="bills-range-error"]')).toBe('La fecha inicial no puede ser posterior a la final.');

    await setDate('bills-to', '');
    http.expectNone((r) => r.url === BILLS_URL);
    expect(text('[data-testid="bills-range-error"]')).toBe('Indica la fecha inicial y la final.');

    ($('[data-testid="bills-today"]') as HTMLButtonElement).click();
    await flush();
    const request = http.expectOne((r) => r.url === BILLS_URL);
    expect(request.request.params.get('from')).toBe(businessToday());
    request.flush([SUMMARY]);
    await flush();
    expect($('[data-testid="bills-range-error"]')).toBeNull();
    expect(text('#issued-bills-title')).toBe('Facturas emitidas hoy');
  });

  it('CA3 shows the empty message when there are no bills today', async () => {
    await create([]);

    expect(text('[data-testid="no-bills"]')).toBe(NO_BILLS_TODAY);
  });

  it('CA3 "Imprimir" fetches the full bill and prints its ticket through HtmlPrinter', async () => {
    await create([SUMMARY]);

    ($('[data-testid="reprint-bill"]') as HTMLButtonElement).click();
    await flush();
    const request = http.expectOne(billUrl('LC-2026-00001'));
    expect(request.request.method).toBe('GET');
    request.flush(BILL);
    await flush();

    expect(print).toHaveBeenCalledTimes(1);
    expect(print.mock.calls[0][0]).toBe(billHtml(BILL));
  });

  it('CA3 a failure loading the bill shows an error toast and does not print', async () => {
    const error = vi.spyOn(toast, 'error');
    await create([SUMMARY]);

    ($('[data-testid="reprint-bill"]') as HTMLButtonElement).click();
    await flush();
    http.expectOne(billUrl('LC-2026-00001')).flush(
      { status: 404, detail: 'La factura no existe.' },
      { status: 404, statusText: 'Not Found' },
    );
    await flush();

    expect(error).toHaveBeenCalledWith('La factura no existe.');
    expect(print).not.toHaveBeenCalled();
  });
});
