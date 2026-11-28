import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { Subject } from 'rxjs';
import { AppNotification } from '../notifications/notification.model';
import { ToastService } from '../notifications/toast.service';
import { SseClient } from '../notifications/sse-client';
import { UNREAD_URL, deliverOrderUrl } from '../notifications/notification.service';
import { BELL_EMPTY, WaiterBell } from './waiter-bell';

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
