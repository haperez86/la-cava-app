import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Role } from '../../core/auth/role';
import { storeTestSession } from '../../core/auth/testing';
import { navItemsFor } from '../../core/layout/nav-items';
import { ToastService } from '../../core/notifications/toast.service';
import { USERNAME_INVALID, NAME_REQUIRED, PASSWORD_LENGTH } from './user-form';
import { User } from './user.model';
import { USERS_URL } from './user.service';
import { UsersPage } from './users-page';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const ADMIN: User = { id: 1, username: 'admin', fullName: 'Administrador demo', role: 'ADMIN', active: true };
const LAURA: User = { id: 2, username: 'laura', fullName: 'Laura Gómez', role: 'WAITER', active: true };
const BETO: User = { id: 3, username: 'beto', fullName: 'Beto Inactivo', role: 'WAITER', active: false };

describe('UsersPage (LCV-HU-21)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<UsersPage>;
  let root: HTMLElement;
  let toast: ToastService;

  async function create(list: User[] = [ADMIN, LAURA, BETO]): Promise<void> {
    storeTestSession('ADMIN');
    fixture = TestBed.createComponent(UsersPage);
    root = fixture.nativeElement as HTMLElement;
    // El loader de httpResource corre en un effect: hace falta un ciclo para que salga la petición.
    fixture.detectChanges();
    http.expectOne(USERS_URL).flush(list);
    await settle();
    await fixture.whenStable();
  }

  const $ = (selector: string) => root.querySelector<HTMLElement>(selector);
  const text = (selector: string) => $(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const rows = () => Array.from(root.querySelectorAll<HTMLElement>('[data-testid="user-row"]'));

  async function type(selector: string, value: string): Promise<void> {
    const input = $(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  /** Clic sin esperar estabilidad: si dispara una petición, se responde con `http.expectOne` antes de esperarla. */
  async function click(selector: string): Promise<void> {
    ($(selector) as HTMLElement).click();
    await settle();
  }

  async function fillNewUser(username: string, name: string, password: string): Promise<void> {
    await click('[data-testid="new-user"]');
    await type('#uf-username', username);
    await type('#uf-name', name);
    await type('#uf-password', password);
  }

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('CA1 lists active and inactive users with role label and state, marking the current session', async () => {
    await create();

    expect(rows()).toHaveLength(3);
    expect(rows()[0].textContent).toContain('Administrador demo');
    expect(rows()[0].textContent).toContain('(tú)');
    expect(rows()[1].textContent).toContain('laura · Mesero');
    expect(rows()[1].querySelector('.pill')?.textContent?.trim()).toBe('Activo');
    expect(rows()[2].querySelector('.pill')?.textContent?.trim()).toBe('Inactivo');
    expect(rows()[2].querySelector('[data-testid="toggle-active"]')?.textContent?.trim()).toBe('Activar');
  });

  it('LCV-HU-38 CA1 the new-user form does not offer the Preparación role', async () => {
    await create();
    await click('[data-testid="new-user"]');
    const options = Array.from(document.querySelectorAll('select option')).map((o) => o.textContent?.trim());
    expect(options).toContain('Mesero');
    expect(options).toContain('Cajero');
    expect(options).toContain('Administrador');
    expect(options).not.toContain('Preparación');
  });

  it('CA1 creating validates username, name and password before sending', async () => {
    await create();

    await fillNewUser('ab', ' ', 'corta12');
    await click('[data-testid="save-user"]');
    await fixture.whenStable();

    expect(text('[data-testid="error-username"]')).toBe(USERNAME_INVALID);
    expect(text('[data-testid="error-name"]')).toBe(NAME_REQUIRED);
    expect(text('[data-testid="error-password"]')).toBe(PASSWORD_LENGTH);
    http.expectNone(USERS_URL);

    await type('#uf-password', 'p'.repeat(73));
    await click('[data-testid="save-user"]');
    await fixture.whenStable();
    expect(text('[data-testid="error-password"]')).toBe(PASSWORD_LENGTH);
    http.expectNone(USERS_URL);
  });

  it('CA1 creating sends POST /users, closes the form, toasts and reloads the list', async () => {
    await create();
    const success = vi.spyOn(toast, 'success');

    await fillNewUser(' Andres.R ', 'Andrés Rojas', 'clave1234');
    await click('[data-testid="save-user"]');
    const request = http.expectOne((r) => r.method === 'POST' && r.url === USERS_URL);
    expect(request.request.body).toEqual({
      username: 'Andres.R',
      name: 'Andrés Rojas',
      role: 'WAITER',
      password: 'clave1234',
    });
    request.flush({ id: 4, username: 'andres.r', fullName: 'Andrés Rojas', role: 'WAITER', active: true });
    await settle();
    fixture.detectChanges();

    expect(success).toHaveBeenCalledWith('Usuario andres.r creado.');
    expect($('app-user-form')).toBeNull();
    http.expectOne((r) => r.method === 'GET' && r.url === USERS_URL).flush([ADMIN, LAURA, BETO]);
    await settle();
    await fixture.whenStable();
  });

  it('CA1 a duplicated username (409) is shown under the username field and the form stays open', async () => {
    await create();

    await fillNewUser('laura', 'Otra Laura', 'clave1234');
    await click('[data-testid="save-user"]');
    http
      .expectOne((r) => r.method === 'POST')
      .flush(
        { status: 409, detail: 'Ya existe un usuario con ese nombre de usuario.' },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    await fixture.whenStable();

    expect(text('[data-testid="error-username"]')).toBe('Ya existe un usuario con ese nombre de usuario.');
    expect($('app-user-form')).not.toBeNull();
  });

  it('CA1 deactivating sends PATCH /users/{id}/active with active=false and reloads', async () => {
    await create();
    const success = vi.spyOn(toast, 'success');

    await click('[data-testid="toggle-active"]'); // first row is the admin (any user can be toggled)
    const request = http.expectOne((r) => r.method === 'PATCH');
    expect(request.request.url).toBe(`${USERS_URL}/1/active`);
    expect(request.request.body).toEqual({ active: false });
    request.flush({ ...ADMIN, active: false });
    await settle();
    fixture.detectChanges();

    expect(success).toHaveBeenCalledWith('Usuario admin desactivado.');
    http.expectOne((r) => r.method === 'GET').flush([ADMIN, LAURA, BETO]);
    await settle();
    await fixture.whenStable();
  });

  it('CA1 activating an inactive user sends active=true', async () => {
    await create();

    (rows()[2].querySelector('[data-testid="toggle-active"]') as HTMLElement).click();
    await settle();
    const request = http.expectOne((r) => r.method === 'PATCH');
    expect(request.request.url).toBe(`${USERS_URL}/3/active`);
    expect(request.request.body).toEqual({ active: true });
    request.flush({ ...BETO, active: true });
    await settle();
    fixture.detectChanges();
    http.expectOne((r) => r.method === 'GET').flush([ADMIN, LAURA, { ...BETO, active: true }]);
    await settle();
    await fixture.whenStable();
  });

  it('CA2 the 409 for the last active administrator is shown in a toast and the list is not reloaded', async () => {
    await create();
    const error = vi.spyOn(toast, 'error');

    await click('[data-testid="toggle-active"]');
    http
      .expectOne((r) => r.method === 'PATCH')
      .flush(
        { status: 409, detail: 'No se puede desactivar el último administrador activo.' },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    await fixture.whenStable();

    expect(error).toHaveBeenCalledWith('No se puede desactivar el último administrador activo.');
    http.expectNone((r) => r.method === 'GET');
  });

  it('CA1 resetting the password validates 8 to 72 characters and sends POST /users/{id}/password', async () => {
    await create();
    const success = vi.spyOn(toast, 'success');

    (rows()[1].querySelector('[data-testid="reset-password"]') as HTMLElement).click();
    await settle();
    await fixture.whenStable();
    await type('#pw-password', 'corta');
    await click('[data-testid="save-password"]');
    await fixture.whenStable();
    expect(text('[data-testid="error-password"]')).toBe(PASSWORD_LENGTH);
    http.expectNone((r) => r.method === 'POST');

    await type('#pw-password', 'nueva-clave-1');
    await click('[data-testid="save-password"]');
    const request = http.expectOne((r) => r.method === 'POST');
    expect(request.request.url).toBe(`${USERS_URL}/2/password`);
    expect(request.request.body).toEqual({ password: 'nueva-clave-1' });
    request.flush(null, { status: 204, statusText: 'No Content' });
    await settle();
    await fixture.whenStable();

    expect(success).toHaveBeenCalledWith('Contraseña de laura restablecida.');
    expect($('app-password-dialog')).toBeNull();
  });
});

describe('/usuarios route (LCV-HU-21, D25)', () => {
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

  it('CA1 ADMIN opens Usuarios and the navigation lists it only for ADMIN', async () => {
    storeTestSession('ADMIN');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/usuarios');
    harness.detectChanges();

    expect(harness.fixture.debugElement.query((el) => el.componentInstance instanceof UsersPage)).not.toBeNull();
    expect(TestBed.inject(Router).url).toBe('/usuarios');
    expect(navItemsFor('ADMIN').some((i) => i.path === 'usuarios')).toBe(true);
    for (const role of ['CASHIER', 'WAITER', 'KITCHEN'] as Role[]) {
      expect(navItemsFor(role).some((i) => i.path === 'usuarios')).toBe(false);
    }
  });

  it.each<[Role, string]>([
    ['CASHIER', '/dashboard'],
    ['WAITER', '/mesas'],
    ['KITCHEN', '/preparacion'],
  ])('CA1 %s is redirected from /usuarios to %s', async (role, home) => {
    storeTestSession(role);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/usuarios');

    expect(TestBed.inject(Router).url).toBe(home);
  });
});
