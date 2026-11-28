import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeSseClient } from '../../core/notifications/testing';
import { REFRESH_BURST_MS } from '../../core/notifications/sse-client';
import { DiningTable } from '../tables/tables.model';
import { Dashboard, DashboardActivity } from './dashboard.model';
import { DashboardPage, NO_SALES_THIS_MONTH } from './dashboard-page';
import { DASHBOARD_URL } from './dashboard.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const TABLES: readonly DiningTable[] = [
  {
    id: 1,
    number: 1,
    active: true,
    status: 'OCCUPIED',
    stage: 'READY',
    openOrders: 2,
    total: 76000,
    waiterName: 'Laura Gómez',
  },
  {
    id: 2,
    number: 2,
    active: true,
    status: 'FREE',
    stage: null,
    openOrders: 0,
    total: 0,
    waiterName: null,
  },
];

const ACTIVITY: readonly DashboardActivity[] = [
  {
    id: 9,
    tableNumber: 1,
    waiterName: 'Laura Gómez',
    createdAt: '2026-11-30T22:10:00Z',
    status: 'READY',
    total: 76000,
  },
  {
    id: 8,
    tableNumber: 2,
    waiterName: 'Camila Torres',
    createdAt: '2026-11-30T21:50:00Z',
    status: 'PENDING',
    total: 18000,
  },
];

const DAY: Omit<Dashboard, 'admin'> = {
  salesToday: { total: 125000, bills: 3 },
  activeOrders: { count: 5, ready: 2 },
  occupiedTables: { occupied: 4, total: 8 },
  receivable: { total: 96000, tables: 3 },
  tables: TABLES,
  activity: ACTIVITY,
};

const ADMIN: Dashboard = {
  ...DAY,
  admin: {
    topProduct: { productId: 7, name: 'Copa de Malbec', units: 14, value: 252000 },
    outOfStock: 2,
    expiring: 1,
    expired: 2,
  },
};

describe('DashboardPage (LCV-HU-19)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<DashboardPage>;
  let root: HTMLElement;
  let sse: ReturnType<typeof fakeSseClient>;

  beforeEach(() => {
    sse = fakeSseClient();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), sse.provider],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.match(() => true);
  });

  async function open(body: Dashboard): Promise<void> {
    fixture = TestBed.createComponent(DashboardPage);
    root = fixture.nativeElement as HTMLElement;
    http.expectOne(DASHBOARD_URL).flush(body);
    await settle();
    fixture.detectChanges();
  }

  const text = (testId: string): string =>
    (root.querySelector(`[data-testid="${testId}"]`)?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('CA1 paints sales today, active orders, occupied tables and receivable', async () => {
    await open({ ...DAY });

    expect(text('card-sales')).toContain('Ventas cobradas hoy');
    expect(text('card-sales-value')).toMatch(/125\.000/);
    expect(text('card-sales')).toContain('3 factura(s)');
    expect(text('card-active-value')).toBe('5');
    expect(text('card-active')).toContain('2 listo(s) para recoger');
    expect(text('card-tables-value')).toBe('4 / 8');
    expect(text('card-receivable-value')).toMatch(/96\.000/);
    expect(text('card-receivable')).toContain('3 mesa(s)');
  });

  it('CA2 the cashier does not see the administrator block', async () => {
    await open({ ...DAY });

    expect(root.querySelector('[data-testid="dashboard-day"]')).not.toBeNull();
    expect(root.querySelector('[data-testid="dashboard-admin"]')).toBeNull();
    expect(root.querySelector('[data-testid="card-top"]')).toBeNull();
    expect(root.querySelector('[data-testid="card-out"]')).toBeNull();
    expect(root.querySelector('[data-testid="alerts-title"]')).toBeNull();
  });

  it('CA2 the administrator sees the top product of the month and the three inventory alerts', async () => {
    await open(ADMIN);

    expect(text('alerts-title')).toBe('Alertas de inventario');
    expect(text('card-top-value')).toBe('Copa de Malbec');
    expect(text('card-top')).toContain('14 unidades');
    expect(text('card-top')).toMatch(/252\.000/);
    expect(text('card-out-value')).toBe('2');
    expect(text('card-expiring-value')).toBe('1');
    expect(text('card-expired-value')).toBe('2');
  });

  it('CA2 a month without sales shows a dash and "Sin ventas este mes"', async () => {
    await open({ ...ADMIN, admin: { ...ADMIN.admin!, topProduct: null } });

    expect(text('card-top-value')).toBe('—');
    expect(text('card-top')).toContain(NO_SALES_THIS_MONTH);
  });

  it('CA2 each alert links to the inventory filtered by its state', async () => {
    await open(ADMIN);

    const href = (testId: string) => root.querySelector(`[data-testid="${testId}"]`)?.getAttribute('href');
    expect(href('card-out')).toBe('/inventario?state=OUT');
    expect(href('card-expiring')).toBe('/inventario?state=EXPIRING');
    expect(href('card-expired')).toBe('/inventario?state=HAS_EXPIRED');
  });

  it('CA3 the dashboard shows the table states and a link to all tables', async () => {
    await open(ADMIN);

    expect(text('tables-title')).toBe('Estado de las mesas');
    const tiles = Array.from(root.querySelectorAll<HTMLElement>('[data-testid="dashboard-table"]'));
    expect(tiles.length).toBe(2);
    expect(tiles[0].textContent).toContain('Mesa 1');
    expect(tiles[0].textContent).toContain('Listo para recoger');
    expect(tiles[1].textContent).toContain('Sin pedidos abiertos');
    expect(root.querySelector('[data-testid="tables-all"]')?.getAttribute('href')).toBe('/mesas');
  });

  it('CA3 the dashboard shows recent orders with their status and total', async () => {
    await open(ADMIN);

    expect(text('activity-title')).toBe('Actividad reciente');
    const rows = Array.from(root.querySelectorAll<HTMLElement>('[data-testid="activity-row"]'));
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Pedido #9 · Mesa 1');
    expect(rows[0].textContent).toContain('Laura Gómez');
    expect(rows[0].textContent).toContain('Listo');
    expect(rows[0].textContent).toMatch(/76\.000/);
    expect(root.querySelector('[data-testid="activity-all"]')?.getAttribute('href')).toBe('/pedidos');
  });

  it('CA1 reloads on order-changed (D43) with a single request per burst', async () => {
    await open({ ...DAY });
    vi.useFakeTimers();
    try {
      sse.orderChanged(1);
      TestBed.tick();
      sse.orderChanged(2);
      TestBed.tick();
      expect(http.match(DASHBOARD_URL).length).toBe(0);
      await vi.advanceTimersByTimeAsync(REFRESH_BURST_MS);
      const reload = http.match(DASHBOARD_URL);
      expect(reload.length).toBe(1);
      reload[0].flush({ ...DAY, activeOrders: { count: 6, ready: 3 } });
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();
      expect(text('card-active-value')).toBe('6');
    } finally {
      vi.useRealTimers();
    }
  });

  it('CA1 a failed load shows the error without cards', async () => {
    fixture = TestBed.createComponent(DashboardPage);
    root = fixture.nativeElement as HTMLElement;
    http.expectOne(DASHBOARD_URL).flush({ detail: 'Falló' }, { status: 500, statusText: 'Server Error' });
    await settle();
    fixture.detectChanges();

    expect(root.querySelector('[data-testid="dashboard-error"]')).not.toBeNull();
    expect(root.querySelector('[data-testid="dashboard-day"]')).toBeNull();
  });
});
