import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { TablesPage } from './tables-page';
import { TABLES_URL, TABS_URL } from './tables.service';

/** HU-37 (D65): el mesero ve "Mis cuentas"; HU-38 CA4: Cajero y Administrador ven "Cuentas"; nadie ve mesas fijas. */
describe('TablesPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [TablesPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it.each<Role>(['ADMIN', 'CASHIER'])('HU-38 CA4 %s sees "Cuentas" (customer tabs) and no fixed tables board or QR management', async (role) => {
    storeTestSession(role);
    const fixture = TestBed.createComponent(TablesPage);
    await fixture.whenStable();
    http.expectOne(TABS_URL).flush([]);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('app-waiter-tabs')).not.toBeNull();
    expect(root.querySelector('h2')?.textContent).toBe('Cuentas');
    expect(root.querySelector('[data-testid="open-tab"]')).not.toBeNull();
    expect(root.querySelector('app-tables-admin')).toBeNull();
    expect(root.querySelector('app-tables-board')).toBeNull();
    expect(root.querySelector('[data-testid="new-table"]')).toBeNull();
    expect(root.querySelector('[data-testid="table-legend"]')).toBeNull();
    http.expectNone(TABLES_URL);
    http.expectNone('/api/v1/orders/mine');
  });

  it('LCV-HU-37 CA3 WAITER sees "Mis cuentas" without the QR scanner or the fixed tables', async () => {
    storeTestSession('WAITER');
    const fixture = TestBed.createComponent(TablesPage);
    await fixture.whenStable();
    http.expectOne(TABS_URL).flush([]);
    http.expectOne('/api/v1/orders/mine').flush([]);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('app-waiter-tabs')).not.toBeNull();
    expect(root.querySelector('h2')?.textContent).toBe('Mis cuentas');
    expect(root.querySelector('app-waiter-tables')).toBeNull();
    expect(root.querySelector('[data-testid="scan-qr"]')).toBeNull();
    expect(root.querySelector('[data-testid="waiter-table-list"]')).toBeNull();
    expect(root.querySelector('app-qr-scan-dialog')).toBeNull();
    expect(root.querySelector('app-tables-admin')).toBeNull();
    expect(root.querySelector('[data-testid="tables-placeholder"]')).toBeNull();
    http.expectNone(TABLES_URL);
  });
});
