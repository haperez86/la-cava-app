import { AuthService } from '../auth/auth.service';
import { storeTestSession } from '../auth/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { AppNotification } from './notification.model';
import { NotificationService, UNREAD_URL, VIBRATION_PATTERN_MS, readNotificationUrl } from './notification.service';
import { OrderChangedEvent, SseClient } from './sse-client';
import { ToastService } from './toast.service';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

function notice(id: number, orderId = 5, table = 3): AppNotification {
  return {
    id,
    type: 'ORDER_READY',
    orderId,
    tableNumber: table,
    message: `Pedido #${orderId} listo · Mesa ${table}`,
    createdAt: '2026-11-28T20:00:00Z',
    readAt: null,
  };
}

describe('NotificationService (LCV-HU-14)', () => {
  let http: HttpTestingController;
  let service: NotificationService;
  let toast: ToastService;
  let vibrate: ReturnType<typeof vi.fn>;
  const connected = signal(false);
  let stream: Subject<AppNotification>;
  const lastOrderChange = signal<OrderChangedEvent | null>(null);

  beforeEach(() => {
    connected.set(false);
    lastOrderChange.set(null);
    stream = new Subject<AppNotification>();
    vibrate = vi.fn(() => true);
    Object.defineProperty(navigator, 'vibrate', { value: vibrate, configurable: true });
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: SseClient, useValue: { connected, lastOrderChange, notification$: stream.asObservable() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    toast = TestBed.inject(ToastService);
    service = TestBed.inject(NotificationService);
  });

  afterEach(() => {
    http.verify();
    delete (navigator as { vibrate?: unknown }).vibrate;
  });

  it('HU-40 CA1 charging an account (order-changed CLOSED) reloads unread so the bell drops the paid notice', async () => {
    stream.next(notice(1, 7, 4));
    expect(service.count()).toBe(1);

    lastOrderChange.set({ orderId: 7, tableId: 3, status: 'CLOSED' });
    TestBed.tick();
    http.expectOne(UNREAD_URL).flush([]);
    await settle();

    expect(service.count()).toBe(0);
  });

  it('CA1 an incoming notification shows the "ready" toast, vibrates and raises the bell counter', () => {
    expect(service.count()).toBe(0);

    stream.next(notice(1, 7, 4));

    expect(toast.toasts().map((t) => [t.kind, t.message])).toEqual([['ready', 'Pedido #7 listo · Mesa 4']]);
    expect(vibrate).toHaveBeenCalledWith([...VIBRATION_PATTERN_MS]);
    expect(service.count()).toBe(1);

    stream.next(notice(2, 8, 2));
    stream.next(notice(2, 8, 2)); // el mismo aviso no cuenta dos veces
    expect(service.count()).toBe(2);
  });

  it('CA1 works without navigator.vibrate (desktop browsers)', () => {
    delete (navigator as { vibrate?: unknown }).vibrate;
    stream.next(notice(1));
    expect(service.count()).toBe(1);
  });

  it('CA2 loads the unread notifications when the stream connects and again after a reconnection', async () => {
    connected.set(true);
    TestBed.tick();
    http.expectOne(UNREAD_URL).flush([notice(1), notice(2, 6)]);
    await settle();
    expect(service.count()).toBe(2);
    expect(service.unread().map((n) => n.id)).toEqual([1, 2]);

    connected.set(false);
    TestBed.tick();
    http.expectNone(UNREAD_URL);
    connected.set(true);
    TestBed.tick();
    http.expectOne(UNREAD_URL).flush([notice(2, 6)]);
    await settle();
    expect(service.count()).toBe(1);
  });

  it('CA3 load() after delivering drops the notifications the backend marked as read', async () => {
    stream.next(notice(1));
    const done = service.load();
    http.expectOne(UNREAD_URL).flush([]);
    await done;
    expect(service.count()).toBe(0);
  });

  it('CA1 (HU-15) an ORDER_CREATED notification shows an info toast without vibrating and raises the counter', () => {
    stream.next({ ...notice(1, 9, 2), type: 'ORDER_CREATED', message: 'Nuevo pedido #9 · Mesa 2' });

    expect(toast.toasts().map((t) => [t.kind, t.message])).toEqual([['info', 'Nuevo pedido #9 · Mesa 2']]);
    expect(vibrate).not.toHaveBeenCalled();
    expect(service.count()).toBe(1);
  });

  it('CA1 (HU-15) markOrderCreatedRead posts read for each ORDER_CREATED only and drops them from the counter', async () => {
    stream.next({ ...notice(1, 9, 2), type: 'ORDER_CREATED' });
    stream.next({ ...notice(2, 10, 2), type: 'ORDER_CREATED' });
    stream.next(notice(3));

    const done = service.markOrderCreatedRead();
    void service.markOrderCreatedRead(); // un segundo llamado no repite los POST en curso
    http.expectOne(readNotificationUrl(1)).flush(null);
    http.expectOne(readNotificationUrl(2)).flush(null);
    await done;

    expect(service.unread().map((n) => n.id)).toEqual([3]);
  });

  it('CA1 (HU-15) a failed read keeps the notification unread', async () => {
    stream.next({ ...notice(1, 9, 2), type: 'ORDER_CREATED' });
    const done = service.markOrderCreatedRead();
    http.expectOne(readNotificationUrl(1)).flush(null, { status: 500, statusText: 'Error' });
    await done;
    expect(service.count()).toBe(1);
  });

  it('CA2 a failed unread request keeps the current list', async () => {
    stream.next(notice(1));
    const done = service.load();
    http.expectOne(UNREAD_URL).flush(null, { status: 500, statusText: 'Error' });
    await done;
    expect(service.count()).toBe(1);
  });
});

describe('NotificationService session scope (LCV-HU-28)', () => {
  let http: HttpTestingController;
  let stream: Subject<AppNotification>;

  beforeEach(() => {
    localStorage.clear();
    storeTestSession('KITCHEN');
    stream = new Subject<AppNotification>();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: SseClient, useValue: { connected: signal(false), lastOrderChange: signal(null), notification$: stream.asObservable() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('CA1 logout clears unread, recent and the panel requests so the next user does not see them', () => {
    const service = TestBed.inject(NotificationService);
    TestBed.tick();
    stream.next({ ...notice(1), type: 'ORDER_CREATED', message: 'Nuevo pedido #5 · Mesa 3' });
    service.requestPanel();
    expect(service.unread()).toHaveLength(1);
    expect(service.recent()).toHaveLength(1);

    TestBed.inject(AuthService).logout();
    TestBed.tick();

    expect(service.unread()).toEqual([]);
    expect(service.recent()).toEqual([]);
    expect(service.panelRequests()).toBe(0);
  });

  it('CA1 a tappable notice toast lasts 8 seconds', () => {
    vi.useFakeTimers();
    try {
      const service = TestBed.inject(NotificationService);
      TestBed.tick();
      stream.next({ ...notice(1), type: 'ORDER_CREATED' });
      const toast = TestBed.inject(ToastService);
      vi.advanceTimersByTime(7999);
      expect(toast.toasts()).toHaveLength(1);
      vi.advanceTimersByTime(1);
      expect(toast.toasts()).toHaveLength(0);
      expect(service.unread()).toHaveLength(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('CA1 a failed markRead keeps the notice counted', async () => {
    const service = TestBed.inject(NotificationService);
    TestBed.tick();
    stream.next({ ...notice(1), type: 'ORDER_CREATED' });

    const pending = service.markRead(1);
    http.expectOne(readNotificationUrl(1)).flush(null, { status: 500, statusText: 'Server Error' });
    await pending;

    expect(service.unread()).toHaveLength(1);
  });
});
