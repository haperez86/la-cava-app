import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { Router } from '@angular/router';
import { Subject } from 'rxjs';
import { AppNotification } from '../notifications/notification.model';
import { ToastService } from '../notifications/toast.service';
import { SseClient } from '../notifications/sse-client';
import { NotificationService, UNREAD_URL, deliverOrderUrl, readNotificationUrl } from '../notifications/notification.service';
import { ORDERS_URL } from '../../features/orders/orders.service';
import { BELL_EMPTY, KITCHEN_EMPTY, WaiterBell } from './waiter-bell';

describe('WaiterBell (LCV-HU-27)', () => {
  let http: HttpTestingController;
  let stream: Subject<AppNotification>;
  let fixture: ComponentFixture<WaiterBell>;
  let root: HTMLElement;

  const notice = (id: number, orderId: number, table: number): AppNotification => ({
    id,
    type: 'ORDER_READY',
    orderId,
    tableNumber: table,
    message: `Pedido #${orderId} listo · Mesa ${table}`,
    createdAt: '2026-11-28T20:00:00Z',
    readAt: null,
  });

  beforeEach(() => {
    stream = new Subject<AppNotification>();
    TestBed.configureTestingModule({
      providers: [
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
    fixture = TestBed.createComponent(WaiterBell);
    root = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => {
    http.verify();
    delete (navigator as { vibrate?: unknown }).vibrate;
  });

  const q = (id: string) => root.querySelector<HTMLElement>(`[data-testid="${id}"]`);
  const qa = (id: string) => Array.from(root.querySelectorAll<HTMLElement>(`[data-testid="${id}"]`));
  const press = (el: HTMLElement) => {
    el.click();
    fixture.detectChanges();
  };

  it('CA1 touching the bell lists the ready orders with order number and table', () => {
    stream.next(notice(1, 41, 3));
    stream.next(notice(2, 42, 7));
    fixture.detectChanges();
    expect(q('bell-panel')).toBeNull();
    expect(q('bell')!.getAttribute('aria-expanded')).toBe('false');

    press(q('bell')!);

    expect(q('bell-panel')).not.toBeNull();
    expect(q('bell')!.getAttribute('aria-expanded')).toBe('true');
    expect(qa('bell-order').map((e) => e.textContent?.trim())).toEqual(['Pedido #41', 'Pedido #42']);
    expect(qa('bell-table').map((e) => e.textContent?.trim())).toEqual(['Mesa 3', 'Mesa 7']);
  });

  it('F2-UI2 a customer ticket queries the order once and shows "Ticket N · Nombre", never "Mesa 0"', async () => {
    stream.next(notice(1, 55, 0));
    fixture.detectChanges();
    press(q('bell')!);
    expect(qa('bell-table')).toHaveLength(0);
    const req = http.expectOne(`${ORDERS_URL}/55`);
    req.flush({ id: 55, tableNumber: 0, accountLabel: 'Laura Gómez · Ticket 12', items: [] });
    await fixture.whenStable();
    fixture.detectChanges();
    fixture.detectChanges();
    expect(qa('bell-table').map((e) => e.textContent?.trim())).toEqual(['Ticket 12 · Laura Gómez']);
    expect(root.textContent).not.toContain('Mesa 0');
    http.expectNone(`${ORDERS_URL}/55`);
  });

  it('F2-UI2 if the order query fails the pill is hidden, never "Mesa 0"', async () => {
    stream.next(notice(1, 56, 0));
    fixture.detectChanges();
    press(q('bell')!);
    http.expectOne(`${ORDERS_URL}/56`).flush('x', { status: 500, statusText: 'Error' });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(qa('bell-table')).toHaveLength(0);
    expect(root.textContent).not.toContain('Mesa 0');
  });

  it('F2-UI2 a fixed table makes no query and keeps "Mesa N"', () => {
    stream.next(notice(1, 57, 5));
    fixture.detectChanges();
    press(q('bell')!);
    expect(qa('bell-table').map((e) => e.textContent?.trim())).toEqual(['Mesa 5']);
    http.expectNone(`${ORDERS_URL}/57`);
  });

  it('CA1 an empty list shows a message', () => {
    press(q('bell')!);
    expect(q('bell-empty')?.textContent?.trim()).toBe(BELL_EMPTY);
    expect(qa('bell-item')).toHaveLength(0);
  });

  it('CA2 "Entregado" delivers the order and the bell counter updates', async () => {
    stream.next(notice(1, 41, 3));
    stream.next(notice(2, 42, 7));
    fixture.detectChanges();
    expect(q('bell-count')?.textContent?.trim()).toBe('2');
    press(q('bell')!);

    press(qa('bell-deliver')[0]);
    const deliver = http.expectOne(deliverOrderUrl(41));
    expect(deliver.request.method).toBe('POST');
    deliver.flush({});
    await vi.waitFor(() => http.expectOne(UNREAD_URL).flush([notice(2, 42, 7)]));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(q('bell-count')?.textContent?.trim()).toBe('1');
    expect(qa('bell-order').map((e) => e.textContent?.trim())).toEqual(['Pedido #42']);
  });

  it('CA2 the counter also grows through SSE while the panel is open', () => {
    press(q('bell')!);
    stream.next(notice(5, 50, 2));
    fixture.detectChanges();
    expect(q('bell-count')?.textContent?.trim()).toBe('1');
    expect(qa('bell-order')).toHaveLength(1);
  });

  it('closes with Escape (focus back on the bell) and with a click outside', () => {
    press(q('bell')!);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(q('bell-panel')).toBeNull();
    expect(document.activeElement).toBe(q('bell'));

    press(q('bell')!);
    expect(q('bell-panel')).not.toBeNull();
    document.body.click();
    fixture.detectChanges();
    expect(q('bell-panel')).toBeNull();
    expect(q('bell')!.getAttribute('aria-expanded')).toBe('false');
  });

  it('CA1 the counter is the deduplicated list: a re-sent notice does not count twice', () => {
    stream.next(notice(1, 41, 3));
    stream.next(notice(2, 41, 3));
    fixture.detectChanges();
    expect(q('bell-count')?.textContent?.trim()).toBe('1');
    expect(q('bell')!.getAttribute('aria-label')).toBe('Avisos: 1 sin leer');
    press(q('bell')!);
    expect(qa('bell-item')).toHaveLength(1);
  });

  it('a 409 on deliver shows an error toast and reloads the unread notices', async () => {
    const toast = TestBed.inject(ToastService);
    const error = vi.spyOn(toast, 'error');
    stream.next(notice(1, 41, 3));
    fixture.detectChanges();
    press(q('bell')!);

    press(qa('bell-deliver')[0]);
    http
      .expectOne(deliverOrderUrl(41))
      .flush({ title: 'Conflict', status: 409, detail: 'El pedido ya fue entregado.' }, { status: 409, statusText: 'Conflict' });
    await vi.waitFor(() => http.expectOne(UNREAD_URL).flush([]));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(error).toHaveBeenCalledOnce();
    expect(qa('bell-item')).toHaveLength(0);
    expect(q('bell-empty')).not.toBeNull();
  });

  it('a double click on "Entregado" sends a single request (busy) and the focus moves to the panel', async () => {
    stream.next(notice(1, 41, 3));
    fixture.detectChanges();
    press(q('bell')!);
    const button = qa('bell-deliver')[0] as HTMLButtonElement;

    button.click();
    button.click();
    fixture.detectChanges();
    expect(button.disabled).toBe(true);
    http.expectOne(deliverOrderUrl(41)).flush({});
    await vi.waitFor(() => http.expectOne(UNREAD_URL).flush([]));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(document.activeElement).toBe(q('bell-panel'));
  });

  it('on mobile the sheet has a tappable backdrop that closes it', () => {
    press(q('bell')!);
    press(q('bell-backdrop')!);
    expect(q('bell-panel')).toBeNull();
    expect(q('bell-backdrop')).toBeNull();
  });
});

describe('WaiterBell kitchen (LCV-HU-28)', () => {
  let http: HttpTestingController;
  let stream: Subject<AppNotification>;
  let fixture: ComponentFixture<WaiterBell>;
  let root: HTMLElement;
  let navigate: ReturnType<typeof vi.fn>;

  const created = (id: number, orderId: number, table: number): AppNotification => ({
    id,
    type: 'ORDER_CREATED',
    orderId,
    tableNumber: table,
    message: `Nuevo pedido #${orderId} · Mesa ${table}`,
    createdAt: '2026-11-28T20:00:00Z',
    readAt: null,
  });

  beforeEach(() => {
    stream = new Subject<AppNotification>();
    navigate = vi.fn().mockResolvedValue(true);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Router, useValue: { navigateByUrl: navigate } },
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
    fixture = TestBed.createComponent(WaiterBell);
    fixture.componentRef.setInput('kind', 'kitchen');
    root = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  const q = (id: string) => root.querySelector<HTMLElement>(`[data-testid="${id}"]`);
  const qa = (id: string) => Array.from(root.querySelectorAll<HTMLElement>(`[data-testid="${id}"]`));
  const press = (el: HTMLElement) => {
    el.click();
    fixture.detectChanges();
  };

  it('CA1 touching the kitchen bell shows the full message, table and time of each notice', () => {
    stream.next(created(1, 41, 3));
    stream.next(created(2, 42, 7));
    fixture.detectChanges();
    expect(q('bell-count')?.textContent?.trim()).toBe('2');

    press(q('bell')!);

    expect(qa('bell-message').map((e) => e.textContent?.trim())).toEqual([
      'Nuevo pedido #42 · Mesa 7',
      'Nuevo pedido #41 · Mesa 3',
    ]);
    expect(qa('bell-table').map((e) => e.textContent?.trim())).toEqual(['Mesa 7', 'Mesa 3']);
    expect(qa('bell-time')[0].textContent?.trim()).not.toBe('');
  });

  it('CA1 the list keeps notices the board already marked as read', () => {
    stream.next(created(1, 41, 3));
    TestBed.inject(NotificationService).markRead(1);
    http.expectOne(readNotificationUrl(1)).flush(null);
    fixture.detectChanges();
    press(q('bell')!);
    expect(qa('bell-message')).toHaveLength(1);
  });

  it('CA1 touching a notice marks it read, goes to the board and closes the panel', async () => {
    stream.next(created(1, 41, 3));
    fixture.detectChanges();
    press(q('bell')!);

    press(q('bell-notice')!);
    const read = http.expectOne(readNotificationUrl(1));
    expect(read.request.method).toBe('POST');
    read.flush(null);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith('/preparacion');
    expect(q('bell-panel')).toBeNull();
    expect(q('bell-count')).toBeNull();
  });

  it('CA1 touching the toast of a notice opens the list with the full message', () => {
    const toast = TestBed.inject(ToastService);
    stream.next(created(1, 41, 3));
    fixture.detectChanges();
    expect(q('bell-panel')).toBeNull();

    toast.toasts()[0].onSelect!();
    fixture.detectChanges();

    expect(q('bell-panel')).not.toBeNull();
    expect(qa('bell-message')[0].textContent?.trim()).toBe('Nuevo pedido #41 · Mesa 3');
  });

  it('CA1 an empty kitchen list shows a message', () => {
    press(q('bell')!);
    expect(q('bell-empty')?.textContent?.trim()).toBe(KITCHEN_EMPTY);
  });
});
