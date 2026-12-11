import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { storeTestSession } from '../../core/auth/testing';
import { ToastService } from '../../core/notifications/toast.service';
import { Product } from '../menu/product.model';
import { CATEGORIES_URL, PRODUCTS_URL } from '../menu/products.service';
import { Order, OrderStatus } from '../orders/order.model';
import { ORDERS_URL } from '../orders/orders.service';
import { TAB_NAME_MAX_LENGTH, TAB_NAME_REQUIRED, TAB_NAME_TOO_LONG } from './open-tab-dialog';
import { CustomerTab } from './tables.model';
import { TABS_URL } from './tables.service';
import { WaiterTabs } from './waiter-tabs';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));
const MINE_URL = `${ORDERS_URL}/mine`;
const ACCOUNT_URL = '/api/v1/tables/21/account';

const LAURA: CustomerTab = {
  id: 21,
  customerName: 'Laura Gómez',
  ticketNumber: 5,
  openOrders: 1,
  total: 36000,
  stage: 'PENDING',
  waiterName: 'Mateo Ruiz',
};
const EMPTY_TAB: CustomerTab = {
  id: 22,
  customerName: 'Pedro',
  ticketNumber: 6,
  openOrders: 0,
  total: 0,
  stage: null,
  waiterName: null,
};

const MALBEC: Product = {
  id: 3,
  name: 'Copa de Malbec',
  categoryId: 1,
  categoryName: 'Vinos',
  price: 18000,
  description: null,
  icon: '🍷',
  minStock: 0,
  active: true,
  seasonName: null,
  seasonUntil: null,
  available: 5,
  state: 'ON_MENU',
  orderable: true,
  blockReason: null,
};

function accountOf(orders: Order[]) {
  return { id: 21, number: 0, account: { orders, total: 36000 } };
}

function order(id: number, status: OrderStatus, tableId = 21): Order {
  return {
    id,
    tableId,
    tableNumber: 0,
    waiterId: 1,
    waiterName: 'Mateo Ruiz',
    status,
    note: null,
    createdAt: '2026-11-29T20:00:00Z',
    items: [{ id: id * 10, productId: 3, productName: 'Copa de Malbec', unitPrice: 18000, quantity: 2, note: null, subtotal: 36000 }],
    total: 36000,
  };
}

describe('WaiterTabs "Mis cuentas" (LCV-HU-37)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<WaiterTabs>;
  let root: HTMLElement;
  let toastError: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    localStorage.clear();
    storeTestSession('WAITER');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    toastError = vi.spyOn(TestBed.inject(ToastService), 'error');
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  async function refresh(): Promise<void> {
    await settle();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function render(tabs: CustomerTab[] = [LAURA], mine: Order[] = []): Promise<void> {
    fixture = TestBed.createComponent(WaiterTabs);
    root = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
    http.expectOne(TABS_URL).flush(tabs);
    http.expectOne(MINE_URL).flush(mine);
    await refresh();
  }

  /** Atiende la recarga que sigue a una acción (lista de cuentas y pedidos propios). */
  async function flushReload(tabs: CustomerTab[], mine: Order[], account?: Order[]): Promise<void> {
    await settle();
    http.expectOne(TABS_URL).flush(tabs);
    http.expectOne(MINE_URL).flush(mine);
    if (account) {
      http.expectOne(ACCOUNT_URL).flush(accountOf(account));
    }
    await refresh();
  }

  const q = (testId: string) => root.querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const text = (testId: string) => q(testId)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  /** Abre la cuenta de Laura: el mesero pide solo `GET /tables/{id}/account` (HU-40 CA2). */
  async function openLaura(account: Order[] = []): Promise<void> {
    await click('tab-card');
    await settle();
    http.expectOne(ACCOUNT_URL).flush(accountOf(account));
    await refresh();
  }

  async function click(testId: string): Promise<void> {
    q(testId)!.click();
    await refresh();
  }

  async function type(value: string): Promise<void> {
    const input = root.querySelector<HTMLInputElement>('#tab-name-input')!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await refresh();
  }

  it('CA1 lists the open tabs from GET /tables/tabs with name, ticket, total and stage', async () => {
    await render([LAURA, EMPTY_TAB]);

    const cards = root.querySelectorAll('[data-testid="tab-card"]');
    expect(cards.length).toBe(2);
    expect(text('tab-card-name')).toBe('Laura Gómez');
    expect(text('tab-card-ticket')).toBe('Ticket 5');
    expect(text('tab-card-total')).toContain('36.000');
    expect(text('tab-card-stage')).toBe('Pendiente');
    expect(cards[1].textContent).toContain('Sin pedidos');
    expect(root.querySelector('h2')?.textContent).toBe('Mis cuentas');
  });

  it('CA1 "Abrir cuenta" blocks an empty name and sends nothing', async () => {
    await render([]);
    await click('open-tab');

    await click('save-tab');

    expect(text('error-customerName')).toBe(TAB_NAME_REQUIRED);
    http.expectNone(TABS_URL);
  });

  it('CA1 a name of only spaces or over 80 characters is invalid', async () => {
    await render([]);
    await click('open-tab');

    await type('   ');
    await click('save-tab');
    expect(text('error-customerName')).toBe(TAB_NAME_REQUIRED);

    await type('x'.repeat(TAB_NAME_MAX_LENGTH + 1));
    await click('save-tab');
    expect(text('error-customerName')).toBe(TAB_NAME_TOO_LONG);
    http.expectNone(TABS_URL);
  });

  it('CA1 creating the tab sends the trimmed name and shows the assigned ticket', async () => {
    await render([]);
    await click('open-tab');
    await type('  Laura Gómez ');

    await click('save-tab');
    const req = http.expectOne(TABS_URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ customerName: 'Laura Gómez' });
    req.flush({ ...EMPTY_TAB, id: 30, customerName: 'Laura Gómez', ticketNumber: 7 }, { status: 201, statusText: 'Created' });
    await flushReload([{ ...EMPTY_TAB, id: 30, customerName: 'Laura Gómez', ticketNumber: 7 }], []);

    expect(text('tab-ticket')).toBe('Ticket 7');
    expect(text('tab-name')).toBe('Laura Gómez');
    // La cuenta nueva ya aparece en la lista.
    expect(root.querySelectorAll('[data-testid="tab-card"]').length).toBe(1);
  });

  it('HU-40 CA4 the "Cuenta abierta" dialog closes with "Cerrar", not "Listo"', async () => {
    await render([]);
    await click('open-tab');
    await type('Laura Gómez');
    await click('save-tab');
    http.expectOne(TABS_URL).flush({ ...EMPTY_TAB, id: 30, customerName: 'Laura Gómez', ticketNumber: 7 }, { status: 201, statusText: 'Created' });
    await flushReload([{ ...EMPTY_TAB, id: 30, customerName: 'Laura Gómez', ticketNumber: 7 }], []);

    expect(text('tab-done')).toBe('Cerrar');
  });

  it('CA1 a 422 on customerName shows the error in the field', async () => {
    await render([]);
    await click('open-tab');
    await type('Laura');

    await click('save-tab');
    http
      .expectOne(TABS_URL)
      .flush({ errors: [{ field: 'customerName', message: 'El nombre es obligatorio.' }] }, { status: 422, statusText: 'Unprocessable Entity' });
    await refresh();

    expect(text('error-customerName')).toBe('El nombre es obligatorio.');
    expect(q('tab-created')).toBeNull();
  });

  it('CA1 other failures when opening a tab show a toast', async () => {
    await render([]);
    await click('open-tab');
    await type('Laura');

    await click('save-tab');
    http.expectOne(TABS_URL).flush({ detail: 'Falla del servidor.' }, { status: 500, statusText: 'Server Error' });
    await refresh();

    expect(toastError).toHaveBeenCalledWith('Falla del servidor.');
  });

  it('CA1 from the new ticket "Agregar pedido" sends the order to the tab without a QR pass', async () => {
    await render([]);
    await click('open-tab');
    await type('Laura Gómez');
    await click('save-tab');
    http.expectOne(TABS_URL).flush({ ...LAURA, openOrders: 0, total: 0, stage: null }, { status: 201, statusText: 'Created' });
    await flushReload([{ ...LAURA, openOrders: 0, total: 0, stage: null }], []);

    await click('tab-add-order');
    http.expectOne((r) => r.url === PRODUCTS_URL).flush({ content: [MALBEC], page: 0, size: 100, totalElements: 1, totalPages: 1 });
    http.expectOne(CATEGORIES_URL).flush([{ id: 1, name: 'Vinos' }]);
    await refresh();
    expect(text('order-eyebrow')).toBe('Laura Gómez · Ticket 5 · Mateo Ruiz');

    root.querySelector<HTMLButtonElement>('[data-product-id="3"] [data-testid="plus"]')!.click();
    await refresh();
    await click('send-order');

    const req = http.expectOne(ORDERS_URL);
    expect(req.request.body).toEqual({ tableId: 21, items: [{ productId: 3, quantity: 1 }] });
    req.flush(order(40, 'PENDING'));
    await flushReload([LAURA], [order(40, 'PENDING')], [order(40, 'PENDING')]);

    expect(q('order-dialog')).toBeNull();
    expect(q('tab-modal')).not.toBeNull();
  });

  it('P7 shows the selections of each item in the orders of the tab', async () => {
    const pending = order(7, 'PENDING');
    await render([LAURA], [{ ...pending, items: [{ ...pending.items[0], selections: [{ groupName: 'Cerveza', productId: 41, productName: 'Club Colombia' }] }] }]);
    await openLaura();
    expect(
      Array.from(root.querySelectorAll('[data-testid="item-selection"]')).map((e) => e.textContent?.trim()),
    ).toEqual(['Cerveza: Club Colombia']);
  });

  it('CA2 a PENDING order has "Listo" and no "Entregado"; it calls POST /orders/{id}/ready', async () => {
    await render([LAURA], [order(7, 'PENDING'), order(8, 'PENDING', 99)]);
    await openLaura();

    expect(root.querySelectorAll('[data-testid="tab-order"]').length).toBe(1);
    expect(text('order-status')).toBe('Pendiente');
    expect(text('mark-ready')).toBe('Listo');
    expect(q('mark-delivered')).toBeNull();

    await click('mark-ready');
    const req = http.expectOne(`${ORDERS_URL}/7/ready`);
    expect(req.request.method).toBe('POST');
    req.flush(order(7, 'READY'));
    await flushReload([LAURA], [order(7, 'READY')], [order(7, 'READY')]);

    expect(text('order-status')).toBe('Listo');
  });

  it('CA2 a historical IN_PREPARATION order also has "Listo"', async () => {
    await render([LAURA], [order(7, 'IN_PREPARATION')]);
    await openLaura();

    expect(text('mark-ready')).toBe('Listo');
    expect(q('mark-delivered')).toBeNull();
  });

  it('CA2 a READY order has "Entregado" and no "Listo"; it calls POST /orders/{id}/deliver', async () => {
    await render([LAURA], [order(7, 'READY')]);
    await openLaura();

    expect(text('mark-delivered')).toBe('Entregado');
    expect(q('mark-ready')).toBeNull();

    await click('mark-delivered');
    const req = http.expectOne(`${ORDERS_URL}/7/deliver`);
    expect(req.request.method).toBe('POST');
    req.flush({ ...order(7, 'READY'), status: 'DELIVERED' });
    await flushReload([LAURA], [], [order(7, 'DELIVERED')]);

    expect(text('order-status')).toBe('Entregado');
  });

  it('HU-40 CA2 delivered orders stay visible as "Entregado", read-only, and the empty message only shows with no orders', async () => {
    await render([LAURA], []);
    await openLaura([order(7, 'DELIVERED'), order(8, 'DELIVERED', 21)]);

    expect(root.querySelectorAll('[data-testid="tab-order"]').length).toBe(2);
    expect(text('order-status')).toBe('Entregado');
    expect(q('mark-ready')).toBeNull();
    expect(q('mark-delivered')).toBeNull();
    expect(q('tab-no-orders')).toBeNull();
  });

  it('HU-40 CA2 the waiter does not see delivered orders of another waiter; with none the empty message shows', async () => {
    await render([LAURA], []);
    await openLaura([{ ...order(9, 'DELIVERED'), waiterId: 77 }]);

    expect(root.querySelectorAll('[data-testid="tab-order"]').length).toBe(0);
    expect(text('tab-no-orders')).toBe('Esta cuenta aún no tiene pedidos en curso.');
  });

  it('CA2 a 409 on "Listo" shows the server message and reloads', async () => {
    await render([LAURA], [order(7, 'PENDING')]);
    await openLaura();

    await click('mark-ready');
    http.expectOne(`${ORDERS_URL}/7/ready`).flush({ detail: 'El pedido ya no está pendiente.' }, { status: 409, statusText: 'Conflict' });
    await flushReload([LAURA], [order(7, 'READY')], [order(7, 'READY')]);

    expect(toastError).toHaveBeenCalledWith('El pedido ya no está pendiente.');
  });

  it('CA3 the waiter does not see the QR scanner or the fixed tables and never loads them', async () => {
    await render();

    expect(q('scan-qr')).toBeNull();
    expect(q('waiter-table-list')).toBeNull();
    expect(root.querySelector('app-qr-scan-dialog')).toBeNull();
    expect(root.textContent).not.toContain('Escanear');
    expect(root.textContent).not.toContain('Mesa');
    http.expectNone('/api/v1/tables');
  });

  it('CA5 the screen is a single column of cards with a full-width "Abrir cuenta" in the 390 px layout', async () => {
    await render([LAURA, EMPTY_TAB]);

    // Sin scroll horizontal: tarjetas y botones usan min-width 0 / overflow-wrap; la estructura es una rejilla de tarjetas.
    expect(q('tab-list')?.classList.contains('tab-grid')).toBe(true);
    expect(q('open-tab')?.classList.contains('open-btn')).toBe(true);
    expect(root.querySelectorAll('button.tab-card').length).toBe(2);
  });

  it('wide screens: "Abrir cuenta" sits in the page header next to the title, not as a detached element', async () => {
    await render([LAURA]);

    const head = root.querySelector('.page-head');
    expect(head?.contains(q('open-tab'))).toBe(true);
    expect(head?.querySelector('h2')).not.toBeNull();
    expect(head?.children.length).toBe(2);
  });
});

describe('WaiterTabs "Cuentas" for Cajero and Administrador (LCV-HU-38 CA4)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<WaiterTabs>;
  let root: HTMLElement;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  const q = (testId: string) => root.querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  async function refresh(): Promise<void> {
    await settle();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function render(role: 'CASHIER' | 'ADMIN', tabs: CustomerTab[]): Promise<void> {
    storeTestSession(role);
    fixture = TestBed.createComponent(WaiterTabs);
    root = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
    http.expectOne(TABS_URL).flush(tabs);
    await refresh();
  }

  it.each<'CASHIER' | 'ADMIN'>(['CASHIER', 'ADMIN'])('%s sees all open tabs (with or without orders) titled "Cuentas" and never calls /orders/mine', async (role) => {
    await render(role, [LAURA, EMPTY_TAB]);

    expect(root.querySelector('h2')?.textContent).toBe('Cuentas');
    expect(root.querySelectorAll('[data-testid="tab-card"]').length).toBe(2);
    expect(q('open-tab')).not.toBeNull();
    http.expectNone(MINE_URL);
  });

  it('shows the orders of any waiter with their status (GET /tables/{id}/account), read-only: no Listo/Entregado', async () => {
    await render('CASHIER', [LAURA]);
    q('tab-card')!.click();
    await settle();
    http.expectOne(TABS_URL).flush([LAURA]);
    http.expectOne('/api/v1/tables/21/account').flush({
      id: 21,
      number: 0,
      account: { orders: [order(31, 'PENDING'), order(32, 'READY'), order(33, 'DELIVERED')], total: 108000 },
    });
    await refresh();

    const statuses = Array.from(root.querySelectorAll('[data-testid="order-status"]')).map((e) => e.textContent?.trim());
    expect(statuses).toEqual(['Pendiente', 'Listo', 'Entregado']);
    expect(q('mark-ready')).toBeNull();
    expect(q('mark-delivered')).toBeNull();
    expect(q('add-order')).not.toBeNull();
  });

  it('"Abrir cuenta" creates the tab with POST /tables/tabs and the new ticket offers "Agregar pedido" with a waiter selector', async () => {
    await render('ADMIN', []);
    q('open-tab')!.click();
    await refresh();
    const input = root.querySelector<HTMLInputElement>('#tab-name-input')!;
    input.value = 'Marta';
    input.dispatchEvent(new Event('input'));
    await refresh();
    q('save-tab')!.click();
    await settle();
    const created = http.expectOne(TABS_URL);
    expect(created.request.method).toBe('POST');
    expect(created.request.body).toEqual({ customerName: 'Marta' });
    created.flush({ ...EMPTY_TAB, id: 40, customerName: 'Marta', ticketNumber: 9 });
    await settle();
    http.expectOne((r) => r.method === 'GET' && r.url === TABS_URL).flush([{ ...EMPTY_TAB, id: 40, customerName: 'Marta', ticketNumber: 9 }]);
    await refresh();
    expect(q('tab-ticket')?.textContent).toContain('Ticket 9');

    q('tab-add-order')!.click();
    await settle();
    http.expectOne((r) => r.url === PRODUCTS_URL).flush({ content: [MALBEC], page: 0, size: 100, totalElements: 1, totalPages: 1 });
    http.expectOne(CATEGORIES_URL).flush([]);
    http.expectOne('/api/v1/users/waiters').flush([{ id: 7, fullName: 'Mateo Ruiz' }]);
    await refresh();

    expect(root.querySelector('#order-waiter')).not.toBeNull();
    expect(root.querySelector('#order-table')).toBeNull();
    expect(q('order-eyebrow')?.textContent).toBe('Marta · Ticket 9');
  });
});
