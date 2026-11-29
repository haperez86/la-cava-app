import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { InventoryPage } from './inventory-page';
import { INVENTORY_URL } from './inventory.service';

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

  it('LCV-HU-19 CA2 /inventario?state=HAS_EXPIRED opens already filtered', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario?state=HAS_EXPIRED');
    expect(http.match((r) => r.url === INVENTORY_URL && r.params.get('state') === 'HAS_EXPIRED').length).toBe(1);
  });

  it('LCV-HU-19 CA2 an unknown ?state= is ignored', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario?state=NOPE');
    const unfiltered = http.match((r) => r.url === INVENTORY_URL);
    expect(unfiltered.length).toBeGreaterThan(0);
    expect(unfiltered.every((r) => !r.request.params.has('state'))).toBe(true);
  });

  it('LCV-HU-24 CA1 clearing a filter that came from ?state= removes it from the URL', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/inventario?state=HAS_EXPIRED');
    http.match((r) => r.url === INVENTORY_URL);
    harness.detectChanges();
    const clear = (harness.routeNativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[data-testid="clear-filters"]',
    )!;
    clear.click();
    await harness.fixture.whenStable();
    expect(TestBed.inject(Router).url).toBe('/inventario');
    const reloads = http.match((r) => r.url === INVENTORY_URL);
    expect(reloads.every((r) => !r.request.params.has('state'))).toBe(true);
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
