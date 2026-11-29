import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { Bill } from '../billing/billing.model';
import { payUrl } from '../billing/billing.service';
import { CASH_CURRENT_URL } from '../cash/cash.service';
import { Order } from '../orders/order.model';
import { SHIFT_CLOSED_FOR_PAYING } from './table-account-dialog';
import { TablesBoard } from './tables-board';
import { TableAccountResponse } from './tables.model';
import { TABLES_URL, tableAccountUrl } from './tables.service';
import { freeTable, occupiedTable } from './testing';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

function order(id: number, status: Order['status'], quantity: number): Order {
  return {
    id,
    tableId: 13,
    tableNumber: 3,
    waiterId: 7,
    waiterName: 'Mateo Ruiz',
    status,
    note: null,
    createdAt: '2026-11-27T20:00:00Z',
    items: [
      { id: id * 10, productId: 3, productName: 'Copa de Malbec', unitPrice: 18000, quantity, note: null, subtotal: 18000 * quantity },
    ],
    total: 18000 * quantity,
  };
}

const ORDERS = [order(20, 'DELIVERED', 2), order(21, 'READY', 1)];
const ACCOUNT: TableAccountResponse = { id: 13, number: 3, account: { orders: ORDERS, total: 54000 } };

const BILL: Bill = {
  id: 1,
  number: 'LC-2026-00001',
  tableId: 13,
  tableNumber: 3,
  accountLabel: 'Mesa 3',
  paymentMethod: 'CASH',
  approvalCode: null,
  receivedAmount: 60000,
  changeAmount: 6000,
  total: 54000,
  customerName: null,
  customerDoc: null,
  customerEmail: null,
  cashierName: 'Carla Gómez',
  createdAt: '2026-11-28T15:00:00Z',
  lines: [{ productId: 3, productName: 'Copa de Malbec', unitPrice: 18000, quantity: 3, subtotal: 54000 }],
  waiterNames: ['Mateo Ruiz'],
  business: { name: 'LA CAVA', tagline: 'Copas y Tablas', nit: '1', address: 'x', phone: '1' },
};

const SESSION = { id: 1, status: 'OPEN' };

describe('Cobrar cuenta desde el detalle de la mesa (LCV-HU-29)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<TablesBoard>;
  let root: HTMLElement;

  async function refresh(): Promise<void> {
    await settle();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function openDetail(role: Role, account: TableAccountResponse = ACCOUNT): Promise<void> {
    localStorage.clear();
    storeTestSession(role);
    TestBed.configureTestingModule({
      imports: [TablesBoard],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TablesBoard);
    root = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
    http.expectOne(TABLES_URL).flush([occupiedTable(13, 3, 'READY', 2, 54000), freeTable(11, 1)]);
    await refresh();
    root.querySelectorAll<HTMLButtonElement>('[data-testid="board-table"]')[1].click();
    await refresh();
    http.expectOne(tableAccountUrl(account.id)).flush(account);
    await refresh();
  }

  const q = (id: string) => root.querySelector<HTMLElement>(`[data-testid="${id}"]`);

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('CA1 Administrator and Cashier see "Cobrar cuenta" on an open account', async () => {
    for (const role of ['ADMIN', 'CASHIER'] as const) {
      TestBed.resetTestingModule();
      await openDetail(role);
      expect(q('account-pay')?.textContent?.trim()).toBe('Cobrar cuenta');
    }
  });

  it('CA1 the button is hidden for the waiter and when the table has no open account', async () => {
    await openDetail('WAITER');
    expect(q('account-pay')).toBeNull();
    TestBed.resetTestingModule();
    await openDetail('CASHIER', { id: 13, number: 3, account: { orders: [], total: 0 } });
    expect(q('account-pay')).toBeNull();
  });

  it('CA1 opens the same HU-17 payment, then closes the detail, refreshes the tables and offers "Imprimir factura"', async () => {
    await openDetail('CASHIER');
    q('account-pay')!.click();
    await refresh();
    http.expectOne(CASH_CURRENT_URL).flush(SESSION);
    await refresh();

    expect(q('shift-closed')).toBeNull();
    expect(q('pay-total')?.textContent?.trim()).toContain('54.000');
    const input = root.querySelector<HTMLInputElement>('input[type="number"]')!;
    input.value = '60000';
    input.dispatchEvent(new Event('input'));
    await refresh();
    q('confirm-pay')!.closest('form')!.dispatchEvent(new Event('submit'));
    await refresh();
    const req = http.expectOne(payUrl(13));
    expect(req.request.body).toMatchObject({ paymentMethod: 'CASH', receivedAmount: 60000 });
    req.flush(BILL);
    await refresh();
    http.expectOne(TABLES_URL).flush([freeTable(13, 3), freeTable(11, 1)]);
    await refresh();

    expect(q('account-dialog')).toBeNull();
    expect(q('paid-number')?.textContent).toContain('LC-2026-00001');
    expect(q('print-bill')?.textContent).toContain('Imprimir factura');
  });

  it('CA2 without an open shift it tells that the Administrator must open the cash register', async () => {
    await openDetail('CASHIER');
    q('account-pay')!.click();
    await refresh();
    http.expectOne(CASH_CURRENT_URL).flush(null, { status: 204, statusText: 'No Content' });
    await refresh();

    expect(q('shift-closed')?.textContent).toContain(SHIFT_CLOSED_FOR_PAYING);
    expect(SHIFT_CLOSED_FOR_PAYING).toBe('La caja está cerrada. El Administrador debe abrirla para cobrar.');
    expect(q('pay-total')).toBeNull();
    expect(q('go-cash')).toBeNull();
  });

  it('CA2 the Administrator gets a link to /arqueo', async () => {
    await openDetail('ADMIN');
    q('account-pay')!.click();
    await refresh();
    http.expectOne(CASH_CURRENT_URL).flush(null, { status: 204, statusText: 'No Content' });
    await refresh();

    expect(q('go-cash')?.getAttribute('href')).toBe('/arqueo');
  });
});
