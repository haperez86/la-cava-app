import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { REFRESH_BURST_MS } from '../../core/notifications/sse-client';
import { fakeSseClient } from '../../core/notifications/testing';
import { HtmlPrinter, PRINT_ERROR } from '../../core/print/print-html';
import { ToastService } from '../../core/notifications/toast.service';
import { billHtml } from './bill-ticket';
import { Bill, OpenAccount } from './billing.model';
import { BillingService, OPEN_ACCOUNTS_URL, payUrl } from './billing.service';
import { NO_OPEN_ACCOUNTS, OpenAccounts, SHIFT_REQUIRED, undeliveredText } from './open-accounts';
import {
  APPROVAL_REQUIRED,
  EMAIL_INVALID,
  RECEIVED_BELOW_TOTAL,
  RECEIVED_DECIMALS,
  TRANSFER_REFERENCE_MAX_LENGTH,
  TRANSFER_REFERENCE_REQUIRED,
  changeOf,
} from './pay-dialog';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const ACCOUNT: OpenAccount = {
  tableId: 7,
  tableNumber: 3,
  items: [
    { productId: 1, productName: 'Copa de vino tinto', unitPrice: 18000, quantity: 3, subtotal: 54000 },
    { productId: 2, productName: 'Tabla La Cava', unitPrice: 58000, quantity: 1, subtotal: 58000 },
  ],
  total: 112000,
  orderCount: 3,
  undeliveredOrders: 2,
};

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
  lines: ACCOUNT.items,
  waiterNames: ['Laura Gómez', 'Andrés Rojas'],
  business: {
    name: 'LA CAVA',
    tagline: 'Copas y Tablas',
    nit: '900.000.000-0 (demo)',
    address: 'Calle 1 # 2-3',
    phone: '300 000 0000',
  },
};

describe('BillingService (LCV-HU-17)', () => {
  let http: HttpTestingController;
  let service: BillingService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(BillingService);
  });

  afterEach(() => http.verify());

  it('CA2 openAccounts() uses GET /billing/open-accounts and pay() POSTs to /billing/tables/{id}/pay', async () => {
    const accounts = service.openAccounts();
    const list = http.expectOne(OPEN_ACCOUNTS_URL);
    expect(list.request.method).toBe('GET');
    list.flush([ACCOUNT]);
    expect(await accounts).toEqual([ACCOUNT]);

    const paid = service.pay(7, { paymentMethod: 'CARD', approvalCode: '123' });
    const pay = http.expectOne('/api/v1/billing/tables/7/pay');
    expect(pay.request.method).toBe('POST');
    expect(pay.request.body).toEqual({ paymentMethod: 'CARD', approvalCode: '123' });
    pay.flush(BILL);
    expect((await paid).number).toBe('LC-2026-00001');
  });
});

describe('changeOf (LCV-HU-17 CA3)', () => {
  it('CA3 returns received minus total, never negative and without float noise', () => {
    expect(changeOf(120000, 112000)).toBe(8000);
    expect(changeOf(100.1, 100)).toBe(0.1);
    expect(changeOf(50, 112000)).toBe(0);
    expect(changeOf(Number.NaN, 1000)).toBe(0);
  });
});

describe('OpenAccounts (LCV-HU-17)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<OpenAccounts>;
  let root: HTMLElement;
  let toast: ToastService;
  let sse: ReturnType<typeof fakeSseClient>;
  let changed: number;
  let print: ReturnType<typeof vi.fn>;

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  async function flush(): Promise<void> {
    await settle();
    await fixture.whenStable();
  }

  async function create(accounts: OpenAccount[], shiftOpen = true): Promise<void> {
    fixture = TestBed.createComponent(OpenAccounts);
    fixture.componentRef.setInput('shiftOpen', shiftOpen);
    root = fixture.nativeElement as HTMLElement;
    changed = 0;
    fixture.componentInstance.changed.subscribe(() => changed++);
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush(accounts);
    await flush();
  }

  async function type(selector: string, value: string): Promise<void> {
    const input = $(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  async function select(selector: string, value: string): Promise<void> {
    const control = $(selector) as HTMLSelectElement;
    control.value = value;
    control.dispatchEvent(new Event('input'));
    control.dispatchEvent(new Event('change'));
    await flush();
  }

  async function click(selector: string): Promise<void> {
    ($(selector) as HTMLElement).click();
    await flush();
  }

  async function openDialog(): Promise<void> {
    await create([ACCOUNT]);
    await click('[data-testid="pay-account"]');
  }

  beforeEach(() => {
    sse = fakeSseClient();
    print = vi.fn().mockResolvedValue(undefined);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        sse.provider,
        { provide: HtmlPrinter, useValue: { print } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => http.verify());

  it('CA1 without an open shift shows the warning with a link to /arqueo and cannot pay', async () => {
    await create([ACCOUNT], false);

    expect(text('[data-testid="shift-required"]')).toContain(SHIFT_REQUIRED);
    expect(($('[data-testid="pay-account"]') as HTMLButtonElement).disabled).toBe(true);
    expect($('[data-testid="go-open-shift"]')?.getAttribute('href')).toBe('/arqueo');
    expect($('app-pay-dialog')).toBeNull();
  });

  it('CA5 (HU-33) the approval number accepts up to 40 characters and the document up to 20; more is rejected', async () => {
    await openDialog();
    await select('#pay-method', 'CARD');

    await type('#pay-approval', 'A'.repeat(41));
    await type('#pay-doc', '1'.repeat(21));
    await click('[data-testid="confirm-pay"]');
    expect(text('[data-testid="error-approval"]')).toBe('Máximo 40 caracteres.');
    expect($('#pay-doc')?.parentElement?.querySelector('.field-error')?.textContent?.trim()).toBe('Máximo 20 caracteres.');
    http.expectNone(payUrl(ACCOUNT.tableId));

    await type('#pay-approval', 'A'.repeat(40));
    await type('#pay-doc', '1'.repeat(20));
    await click('[data-testid="confirm-pay"]');
    const request = http.expectOne(payUrl(ACCOUNT.tableId));
    expect(request.request.body).toEqual({
      paymentMethod: 'CARD',
      approvalCode: 'A'.repeat(40),
      customerDoc: '1'.repeat(20),
    });
    request.flush(BILL);
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();
  });

  it('S7 (Fase 1) the payment sends an Idempotency-Key and reuses it when the same payment is retried after a network error', async () => {
    await openDialog();
    await click('[data-testid="confirm-pay"]');
    const first = http.expectOne(payUrl(ACCOUNT.tableId));
    const key = first.request.headers.get('Idempotency-Key');
    expect(key).toMatch(/^[0-9a-f-]{36}$/);
    first.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
    await flush();

    await click('[data-testid="confirm-pay"]');
    const retry = http.expectOne(payUrl(ACCOUNT.tableId));
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    retry.flush(BILL);
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();
  });

  it('CA2 (HU-33) "Ver detalle completo" is offered next to "Cobrar cuenta" on every account', async () => {
    await create([ACCOUNT, { ...ACCOUNT, tableId: 8, tableNumber: 4 }]);

    const cards = Array.from(root.querySelectorAll('[data-testid="account-card"]'));
    for (const card of cards) {
      expect(card.querySelector('[data-testid="account-detail"]')?.textContent?.trim()).toBe('Ver detalle completo');
      expect(card.querySelector('[data-testid="pay-account"]')?.textContent?.trim()).toBe('Cobrar cuenta');
    }
  });

  it('CA1 with an open shift there is no warning and the account can be charged', async () => {
    await create([ACCOUNT], true);

    expect($('[data-testid="shift-required"]')).toBeNull();
    expect(($('[data-testid="pay-account"]') as HTMLButtonElement).disabled).toBe(false);
  });

  it('CA2 shows the consolidated items, the total and the "N sin entregar" warning', async () => {
    await create([ACCOUNT, { ...ACCOUNT, tableId: 8, tableNumber: 4, undeliveredOrders: 0 }]);

    const cards = Array.from(root.querySelectorAll('[data-testid="account-card"]'));
    expect(cards).toHaveLength(2);
    const lines = Array.from(cards[0].querySelectorAll('[data-testid="account-line"]'));
    expect(lines).toHaveLength(2);
    expect(lines[0].textContent).toContain('3 × Copa de vino tinto');
    expect(lines[0].textContent).toContain('54.000');
    expect(cards[0].querySelector('[data-testid="account-total"]')?.textContent).toContain('112.000');
    expect(cards[0].querySelector('[data-testid="undelivered"]')?.textContent?.trim()).toBe(
      undeliveredText(2),
    );
    expect(undeliveredText(2)).toBe('2 sin entregar');
    expect(cards[1].querySelector('[data-testid="undelivered"]')).toBeNull();
  });

  it('CA2 without accounts shows the empty message', async () => {
    await create([]);

    expect(text('[data-testid="no-accounts"]')).toBe(NO_OPEN_ACCOUNTS);
  });

  it('CA3 cash received below the total shows the error and sends nothing', async () => {
    await openDialog();
    expect(text('[data-testid="pay-total"]')).toContain('112.000');
    // Arranca en el total: sin vueltas.
    expect(text('[data-testid="pay-change"]')).toContain('0');

    await type('#pay-received', '100000');
    await click('[data-testid="confirm-pay"]');

    expect(text('[data-testid="error-received"]')).toBe(RECEIVED_BELOW_TOTAL);
    http.expectNone(payUrl(7));

    await type('#pay-received', '112000.555');
    await click('[data-testid="confirm-pay"]');
    expect(text('[data-testid="error-received"]')).toBe(RECEIVED_DECIMALS);
    http.expectNone(payUrl(7));
  });

  it('CA3 shows the change while typing a received value above the total', async () => {
    await openDialog();

    await type('#pay-received', '120000');

    expect(text('[data-testid="pay-change"]')).toContain('8.000');
    expect($('[data-testid="error-received"]')).toBeNull();
  });

  it('CA3 card without approval number is rejected before sending; with it, the body carries the code', async () => {
    await openDialog();
    await select('#pay-method', 'CARD');
    expect($('#pay-received')).toBeNull();

    await click('[data-testid="confirm-pay"]');
    expect(text('[data-testid="error-approval"]')).toBe(APPROVAL_REQUIRED);
    http.expectNone(payUrl(7));

    await type('#pay-approval', '  845921 ');
    await click('[data-testid="confirm-pay"]');
    const request = http.expectOne(payUrl(7));
    expect(request.request.body).toEqual({ paymentMethod: 'CARD', approvalCode: '845921' });
    request.flush({ ...BILL, paymentMethod: 'CARD', changeAmount: null });
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
  });

  it('CA3 a malformed email is rejected before sending', async () => {
    await openDialog();

    await type('#pay-email', 'no-es-correo');
    await click('[data-testid="confirm-pay"]');

    expect(text('[data-testid="error-email"]')).toBe(EMAIL_INVALID);
    http.expectNone(payUrl(7));
  });

  it('CA3 a 422 from the server is shown under the field', async () => {
    await openDialog();

    await click('[data-testid="confirm-pay"]');
    http.expectOne(payUrl(7)).flush(
      { status: 422, errors: [{ field: 'receivedAmount', message: 'El valor recibido es menor que el total.' }] },
      { status: 422, statusText: 'Unprocessable Content' },
    );
    await flush();

    expect(text('[data-testid="error-received"]')).toBe('El valor recibido es menor que el total.');
    expect($('app-pay-dialog')).not.toBeNull();
  });

  it('CA4 a successful payment posts the body, shows the invoice with the change, closes the modal and reloads', async () => {
    await openDialog();

    await type('#pay-received', '120000');
    await type('#pay-name', '  Ana Pérez ');
    await click('[data-testid="confirm-pay"]');
    const request = http.expectOne(payUrl(7));
    expect(request.request.body).toEqual({
      paymentMethod: 'CASH',
      receivedAmount: 120000,
      customerName: 'Ana Pérez',
    });
    request.flush(BILL);
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();

    expect(text('app-payment-done h3')).toBe('Pago registrado');
    expect(text('[data-testid="paid-number"]')).toContain('LC-2026-00001');
    expect(text('[data-testid="paid-number"]')).toContain('Mesa 3');
    expect(text('[data-testid="paid-change"]')).toContain('8.000');
    expect($('app-pay-dialog')).toBeNull();
    expect(changed).toBe(1);
    expect(text('[data-testid="no-accounts"]')).toBe(NO_OPEN_ACCOUNTS);
  });

  it('CA4 a 409 (no shift or account already charged) shows the message, closes the modal and reloads', async () => {
    await openDialog();
    const error = vi.spyOn(toast, 'error');

    await click('[data-testid="confirm-pay"]');
    http.expectOne(payUrl(7)).flush(
      { status: 409, detail: 'La mesa no tiene pedidos abiertos para cobrar.' },
      { status: 409, statusText: 'Conflict' },
    );
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();

    expect(error).toHaveBeenCalledWith('La mesa no tiene pedidos abiertos para cobrar.');
    expect($('app-pay-dialog')).toBeNull();
    expect(changed).toBe(1);
  });

  async function payAndOpenReceipt(bill: Bill): Promise<void> {
    await openDialog();
    await click('[data-testid="confirm-pay"]');
    http.expectOne(payUrl(7)).flush(bill);
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();
  }

  it('HU-18 CA1 after paying shows "Pago registrado" and "Imprimir factura" prints through HtmlPrinter without window.open', async () => {
    const open = vi.spyOn(window, 'open');
    await payAndOpenReceipt(BILL);

    expect(text('app-payment-done h3')).toBe('Pago registrado');
    expect(text('[data-testid="print-bill"]')).toBe('Imprimir factura');
    expect(text('[data-testid="paid-received"]')).toContain('120.000');
    expect(text('[data-testid="paid-change"]')).toContain('8.000');

    await click('[data-testid="print-bill"]');

    expect(print).toHaveBeenCalledTimes(1);
    expect(print.mock.calls[0][0]).toBe(billHtml(BILL));
    expect(open).not.toHaveBeenCalled();
    await click('[data-testid="paid-close"]');
    expect($('app-payment-done')).toBeNull();
    open.mockRestore();
  });

  it('HU-18 CA1 a card payment shows the approval code and no received/change rows', async () => {
    await payAndOpenReceipt({ ...BILL, paymentMethod: 'CARD', approvalCode: 'A-99', receivedAmount: null, changeAmount: null });

    expect(text('[data-testid="paid-approval"]')).toBe('A-99');
    expect($('[data-testid="paid-received"]')).toBeNull();
    expect($('[data-testid="paid-change"]')).toBeNull();
  });

  it('HU-32 CA1 the transfer reference field only appears with Transferencia and is required before sending', async () => {
    await openDialog();
    expect($('#pay-reference')).toBeNull();

    await select('#pay-method', 'TRANSFER');
    expect($('#pay-reference')).not.toBeNull();
    expect($('#pay-received')).toBeNull();

    await click('[data-testid="confirm-pay"]');
    expect(text('[data-testid="error-reference"]')).toBe(TRANSFER_REFERENCE_REQUIRED);
    http.expectNone(payUrl(7));

    await type('#pay-reference', '   ');
    await click('[data-testid="confirm-pay"]');
    expect(text('[data-testid="error-reference"]')).toBe(TRANSFER_REFERENCE_REQUIRED);
    http.expectNone(payUrl(7));

    await type('#pay-reference', 'T'.repeat(TRANSFER_REFERENCE_MAX_LENGTH + 1));
    await click('[data-testid="confirm-pay"]');
    expect(text('[data-testid="error-reference"]')).toContain(String(TRANSFER_REFERENCE_MAX_LENGTH));
    http.expectNone(payUrl(7));

    await select('#pay-method', 'CASH');
    expect($('#pay-reference')).toBeNull();
  });

  it('HU-32 CA1 paying by transfer sends the trimmed reference and the receipt shows it', async () => {
    await openDialog();
    await select('#pay-method', 'TRANSFER');

    await type('#pay-reference', '  TRF-20261128-0457 ');
    await click('[data-testid="confirm-pay"]');
    const request = http.expectOne(payUrl(7));
    expect(request.request.body).toEqual({ paymentMethod: 'TRANSFER', transferReference: 'TRF-20261128-0457' });
    request.flush({
      ...BILL,
      paymentMethod: 'TRANSFER',
      receivedAmount: null,
      changeAmount: null,
      transferReference: 'TRF-20261128-0457',
    });
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();

    expect(text('[data-testid="paid-reference"]')).toBe('TRF-20261128-0457');
  });

  it('HU-32 CA1 a 422 on transferReference is shown under the field', async () => {
    await openDialog();
    await select('#pay-method', 'TRANSFER');
    await type('#pay-reference', 'TRF-1');

    await click('[data-testid="confirm-pay"]');
    http.expectOne(payUrl(7)).flush(
      { status: 422, errors: [{ field: 'transferReference', message: 'Indica la referencia de la transferencia.' }] },
      { status: 422, statusText: 'Unprocessable Content' },
    );
    await flush();

    expect(text('[data-testid="error-reference"]')).toBe('Indica la referencia de la transferencia.');
  });

  it('HU-32 CA1 the 80 mm ticket prints the transfer reference only when the bill has one', () => {
    const withReference = billHtml({ ...BILL, paymentMethod: 'TRANSFER', transferReference: 'TRF-<1>' });
    expect(withReference).toContain('Referencia transferencia: TRF-&lt;1&gt;');
    expect(billHtml(BILL)).not.toContain('Referencia transferencia');
  });

  it('S1 the payment method select offers Efectivo, Nequi, Daviplata, Transferencia and Datáfono, in that order', async () => {
    await openDialog();

    const options = Array.from(root.querySelectorAll('#pay-method option')).map((o) => o.textContent?.trim());
    expect(options).toEqual(['Efectivo', 'Nequi', 'Daviplata', 'Transferencia', 'Datáfono']);
  });

  it('S1 Nequi and Daviplata require a reference (own message), hide the cash and approval fields and send it trimmed', async () => {
    await openDialog();

    for (const [method, name] of [
      ['NEQUI', 'Nequi'],
      ['DAVIPLATA', 'Daviplata'],
    ] as const) {
      await select('#pay-method', method);
      expect($('#pay-reference')).not.toBeNull();
      expect($('#pay-received')).toBeNull();
      expect($('#pay-approval')).toBeNull();
      expect(text('label[for="pay-reference"]')).toBe(`Referencia del pago de ${name} *`);

      await type('#pay-reference', '');
      await click('[data-testid="confirm-pay"]');
      expect(text('[data-testid="error-reference"]')).toBe(`Indica la referencia del pago de ${name}.`);
      http.expectNone(payUrl(7));

      await type('#pay-reference', 'R'.repeat(TRANSFER_REFERENCE_MAX_LENGTH + 1));
      await click('[data-testid="confirm-pay"]');
      expect(text('[data-testid="error-reference"]')).toContain(String(TRANSFER_REFERENCE_MAX_LENGTH));
      http.expectNone(payUrl(7));
    }

    await select('#pay-method', 'NEQUI');
    await type('#pay-reference', '  NQ-123 ');
    await click('[data-testid="confirm-pay"]');
    const request = http.expectOne(payUrl(7));
    expect(request.request.body).toEqual({ paymentMethod: 'NEQUI', transferReference: 'NQ-123' });
    request.flush({
      ...BILL,
      paymentMethod: 'NEQUI',
      receivedAmount: null,
      changeAmount: null,
      transferReference: 'NQ-123',
    });
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();

    expect(text('[data-testid="paid-method"]')).toBe('Nequi');
    expect(text('[data-testid="paid-reference"]')).toBe('NQ-123');
  });

  it('S1 paying with Daviplata sends the reference and the receipt names the method', async () => {
    await openDialog();
    await select('#pay-method', 'DAVIPLATA');
    await type('#pay-reference', 'DV-9');

    await click('[data-testid="confirm-pay"]');
    const request = http.expectOne(payUrl(7));
    expect(request.request.body).toEqual({ paymentMethod: 'DAVIPLATA', transferReference: 'DV-9' });
    request.flush({ ...BILL, paymentMethod: 'DAVIPLATA', receivedAmount: null, changeAmount: null, transferReference: 'DV-9' });
    await flush();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();

    expect(text('[data-testid="paid-method"]')).toBe('Daviplata');
  });

  it('S1/S14 the 80 mm ticket names Nequi, Daviplata, Transferencia and Transferencia sin especificar with their reference', () => {
    const nequi = billHtml({ ...BILL, paymentMethod: 'NEQUI', transferReference: 'NQ-1' });
    expect(nequi).toContain('Medio de pago: Nequi');
    expect(nequi).toContain('Referencia Nequi: NQ-1');
    const daviplata = billHtml({ ...BILL, paymentMethod: 'DAVIPLATA', transferReference: 'DV-1' });
    expect(daviplata).toContain('Medio de pago: Daviplata');
    expect(daviplata).toContain('Referencia Daviplata: DV-1');
    const transfer = billHtml({ ...BILL, paymentMethod: 'TRANSFER', legacyTransfer: false, transferReference: 'T-1' });
    expect(transfer).toContain('Medio de pago: Transferencia<');
    const legacy = billHtml({ ...BILL, paymentMethod: 'TRANSFER', legacyTransfer: true, transferReference: 'T-0' });
    expect(legacy).toContain('Medio de pago: Transferencia sin especificar');
    expect(legacy).toContain('Referencia transferencia: T-0');
  });

  it('S14 the receipt of a historical TRANSFER shows "Transferencia sin especificar"', async () => {
    await payAndOpenReceipt({
      ...BILL,
      paymentMethod: 'TRANSFER',
      legacyTransfer: true,
      receivedAmount: null,
      changeAmount: null,
      transferReference: 'T-0',
    });

    expect(text('[data-testid="paid-method"]')).toBe('Transferencia sin especificar');
  });

  it('HU-18 CA1 a printing failure shows an error toast', async () => {
    const error = vi.spyOn(toast, 'error');
    print.mockRejectedValueOnce(new Error(PRINT_ERROR));
    await payAndOpenReceipt(BILL);

    await click('[data-testid="print-bill"]');

    expect(error).toHaveBeenCalledWith(PRINT_ERROR);
  });

  it('CA4 reloads the accounts when an order-changed event arrives (D43, D46)', async () => {
    await create([ACCOUNT]);

    sse.orderChanged(5);
    await new Promise((resolve) => setTimeout(resolve, REFRESH_BURST_MS + 50));
    http.expectOne(OPEN_ACCOUNTS_URL).flush([]);
    await flush();

    expect(text('[data-testid="no-accounts"]')).toBe(NO_OPEN_ACCOUNTS);
  });
});
