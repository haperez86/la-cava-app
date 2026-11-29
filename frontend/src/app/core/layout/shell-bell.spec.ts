import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject } from 'rxjs';
import { Role } from '../auth/role';
import { storeTestSession } from '../auth/testing';
import { AppNotification } from '../notifications/notification.model';
import { SseClient } from '../notifications/sse-client';
import { ToastService } from '../notifications/toast.service';
import { Shell } from './shell';

@Component({ template: '' })
class Blank {}

describe('Shell bell (LCV-HU-14)', () => {
  let http: HttpTestingController;
  let stream: Subject<AppNotification>;

  beforeEach(() => {
    localStorage.clear();
    stream = new Subject<AppNotification>();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '', component: Shell, children: [{ path: 'mesas', component: Blank }] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: SseClient,
          useValue: {
            start: () => undefined,
            stop: () => undefined,
            connected: signal(false),
            reconnections: signal(0),
            lastOrderChange: signal(null),
            notification$: stream.asObservable(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    Object.defineProperty(navigator, 'vibrate', { value: vi.fn(), configurable: true });
  });

  afterEach(() => {
    http.match('/api/v1/health');
    http.verify();
    delete (navigator as { vibrate?: unknown }).vibrate;
    localStorage.clear();
  });

  let harness: RouterTestingHarness;

  async function open(role: Role): Promise<HTMLElement> {
    storeTestSession(role);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/mesas');
    harness.detectChanges();
    return harness.fixture.nativeElement as HTMLElement;
  }

  const notice = (id: number): AppNotification => ({
    id,
    type: 'ORDER_READY',
    orderId: id,
    tableNumber: 3,
    message: `Pedido #${id} listo · Mesa 3`,
    createdAt: '2026-11-28T20:00:00Z',
    readAt: null,
  });

  it('CA1 the waiter bell shows the unread counter that grows with each notification', async () => {
    const root = await open('WAITER');
    const bell = root.querySelector<HTMLAnchorElement>('[data-testid="bell"]')!;
    expect(bell.getAttribute('aria-label')).toBe('Avisos: ninguno sin leer');
    expect(root.querySelector('[data-testid="bell-count"]')).toBeNull();

    stream.next(notice(1));
    stream.next(notice(2));
    harness.detectChanges();

    expect(root.querySelector('[data-testid="bell-count"]')?.textContent?.trim()).toBe('2');
    expect(bell.getAttribute('aria-label')).toBe('Avisos: 2 sin leer');
  });

  it('CA1 (HU-15) the kitchen bell shows the unread counter', async () => {
    const root = await open('KITCHEN');

    stream.next({ ...notice(1), type: 'ORDER_CREATED', message: 'Nuevo pedido #1 · Mesa 3' });
    harness.detectChanges();

    expect(root.querySelector('[data-testid="bell-count"]')?.textContent?.trim()).toBe('1');
  });

  it.each<Role>(['ADMIN', 'CASHIER'])('HU-38 CA2 %s bell lists "Cuenta lista para cobrar" notices and counts them', async (role) => {
    const root = await open(role);
    expect(root.querySelector('[data-testid="bell"]')).not.toBeNull();
    expect(root.querySelector('[data-testid="bell-count"]')).toBeNull();

    stream.next({ ...notice(5), message: 'Cuenta lista para cobrar · Ana Pérez (ticket 7)' });
    harness.detectChanges();

    expect(root.querySelector('[data-testid="bell-count"]')?.textContent?.trim()).toBe('1');
    root.querySelector<HTMLButtonElement>('[data-testid="bell"]')!.click();
    harness.detectChanges();
    expect(root.querySelector('[data-testid="bell-panel"] h3')?.textContent).toContain('Cuentas por cobrar');
    expect(root.querySelector('[data-testid="bell-message"]')?.textContent).toContain(
      'Cuenta lista para cobrar · Ana Pérez (ticket 7)',
    );
    expect(root.querySelector('[data-testid="bell-deliver"]')).toBeNull();
  });

  it('HU-38 CA2 a "Cuenta lista para cobrar" notice also shows a toast', async () => {
    await open('CASHIER');
    stream.next({ ...notice(6), message: 'Cuenta lista para cobrar · Luis (ticket 8)' });
    expect(TestBed.inject(ToastService).toasts().map((t) => t.message)).toContain('Cuenta lista para cobrar · Luis (ticket 8)');
  });

  it('HU-27 the topbar gets the elevation class only while the bell sheet is open', async () => {
    const root = await open('WAITER');
    const topbar = root.querySelector<HTMLElement>('.topbar')!;
    const bell = root.querySelector<HTMLButtonElement>('[data-testid="bell"]')!;
    expect(topbar.classList.contains('sheet-open')).toBe(false);

    bell.click();
    harness.detectChanges();
    expect(topbar.classList.contains('sheet-open')).toBe(true);

    bell.click();
    harness.detectChanges();
    expect(topbar.classList.contains('sheet-open')).toBe(false);
  });
});
