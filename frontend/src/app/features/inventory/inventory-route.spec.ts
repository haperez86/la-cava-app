import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { InventoryPage } from './inventory-page';
import { INVENTORY_URL, PRODUCTS_URL } from './inventory.service';

/** D32: /inventario "Inventario" solo para ADMIN; los demás roles vuelven a su pantalla inicial. */
describe('/inventario route', () => {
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

  it('LCV-HU-04 ADMIN opens Inventario', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario');
    harness.detectChanges();

    expect(harness.fixture.debugElement.query((el) => el.componentInstance instanceof InventoryPage)).not.toBeNull();
    expect(TestBed.inject(Router).url).toBe('/inventario');
  });

  it('LCV-HU-19 CA2 /inventario?state=OUT opens Productos already filtered by stock state', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario?state=OUT');
    harness.detectChanges();
    const select = (harness.routeNativeElement as HTMLElement).querySelector<HTMLSelectElement>('#inventory-stock-state');
    expect(select?.value).toBe('OUT');
    const lists = http.match((r) => r.url === PRODUCTS_URL && r.params.get('size') === '100');
    expect(lists.length).toBe(1);
  });

  it('LCV-HU-19 CA2 an unknown or expiry-only ?state= is ignored and the product view opens unfiltered', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario?state=HAS_EXPIRED');
    harness.detectChanges();
    const select = (harness.routeNativeElement as HTMLElement).querySelector<HTMLSelectElement>('#inventory-stock-state');
    expect(select?.value).toBe('');
    const lists = http.match((r) => r.url === PRODUCTS_URL && r.params.get('size') === '12');
    expect(lists.length).toBe(1);
    expect(http.match((r) => r.url === INVENTORY_URL).length).toBe(0);
  });

  it.each<[Role, string]>([
    ['CASHIER', '/dashboard'],
    ['WAITER', '/mesas'],
    ['KITCHEN', '/preparacion'],
  ])('LCV-HU-04 %s is redirected to %s', async (role, home) => {
    storeTestSession(role);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario');

    expect(TestBed.inject(Router).url).toBe(home);
  });
});
