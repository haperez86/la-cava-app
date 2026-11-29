import { HttpClient } from '@angular/common/http';
import { Service, computed, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { AppNotification } from './notification.model';
import { SseClient } from './sse-client';
import { ToastService } from './toast.service';

export const UNREAD_URL = '/api/v1/notifications/unread';
export const readNotificationUrl = (id: number) => `/api/v1/notifications/${id}/read`;
export const deliverOrderUrl = (orderId: number) => `/api/v1/orders/${orderId}/deliver`;
const RECENT_LIMIT = 20;
const TAPPABLE_TOAST_MS = 8000;
export const VIBRATION_PATTERN_MS: readonly number[] = [200, 100, 200];

/**
 * Avisos del usuario (LCV-HU-14, D42): el contador de la campana sale de `unread`. Un aviso que llega por SSE suma al
 * contador, muestra el toast y vibra; al conectar y al reconectar el canal se vuelve a consultar `unread` (CA2).
 */
@Service()
export class NotificationService {
  readonly #http = inject(HttpClient);
  readonly #sse = inject(SseClient);
  readonly #toast = inject(ToastService);
  readonly #auth = inject(AuthService);

  readonly #marking = new Set<number>();
  readonly #unread = signal<readonly AppNotification[]>([]);
  readonly unread = this.#unread.asReadonly();
  readonly count = computed(() => this.#unread().length);

  /**
   * HU-28: avisos de la sesión (más reciente primero, máximo `RECENT_LIMIT`). A diferencia de `unread`, no pierde los
   * `ORDER_CREATED` que el tablero marca leídos solos: es lo que lista la campana de Preparación.
   */
  readonly #recent = signal<readonly AppNotification[]>([]);
  readonly recent = this.#recent.asReadonly();

  /** HU-28: cada toque a un toast de aviso incrementa el contador; la campana abierta lo observa. */
  readonly #panelRequests = signal(0);
  readonly panelRequests = this.#panelRequests.asReadonly();

  constructor() {
    // Servicio singleton: al cerrar sesión o entrar otro usuario se descartan los avisos del anterior.
    let currentUser: number | null | undefined;
    effect(() => {
      const id = this.#auth.user()?.id ?? null;
      if (currentUser !== undefined && id !== currentUser) {
        untracked(() => {
          this.#unread.set([]);
          this.#recent.set([]);
          this.#panelRequests.set(0);
          this.#marking.clear();
        });
      }
      currentUser = id;
    });
    this.#sse.notification$.pipe(takeUntilDestroyed()).subscribe((n) => this.#received(n));
    // LCV-HU-40 CA1: al cobrar una cuenta el backend marca leído su aviso; el `order-changed` CLOSED refresca el contador.
    effect(() => {
      const change = this.#sse.lastOrderChange();
      if (change?.status === 'CLOSED') {
        untracked(() => void this.load());
      }
    });
    effect(() => {
      if (this.#sse.connected()) {
        untracked(() => void this.load());
      }
    });
  }

  /** CA2 y CA3: reemplaza la lista con los avisos no leídos del servidor (también tras entregar un pedido). */
  async load(): Promise<void> {
    try {
      const unread = await firstValueFrom(this.#http.get<AppNotification[]>(UNREAD_URL));
      this.#unread.set(unread);
      this.#remember(unread);
    } catch {
      // Sin conexión: se conserva lo que ya hay; se reintenta al reconectar.
    }
  }

  /** HU-28: pide a la campana que abra su lista (toque a un toast de aviso). */
  requestPanel(): void {
    this.#panelRequests.update((n) => n + 1);
  }

  /** HU-28: tocar un aviso lo marca leído (`POST /notifications/{id}/read`); un fallo se ignora. */
  async markRead(id: number): Promise<void> {
    if (this.#marking.has(id)) {
      return;
    }
    this.#marking.add(id);
    try {
      await firstValueFrom(this.#http.post<void>(readNotificationUrl(id), null));
      this.#unread.update((list) => list.filter((n) => n.id !== id));
    } catch {
      // `unread` lo traerá de nuevo.
    } finally {
      this.#marking.delete(id);
    }
  }

  /**
   * HU-27: "Entregado" desde la campana (`POST /orders/{id}/deliver`, el mismo de HU-14; el backend marca leídos sus
   * avisos). Con éxito o error (p. ej. 409) se recarga `unread` para que el contador refleje el servidor; el error se
   * propaga al llamador.
   */
  async deliverOrder(orderId: number): Promise<void> {
    try {
      await firstValueFrom(this.#http.post<unknown>(deliverOrderUrl(orderId), null));
    } finally {
      await this.load();
    }
  }

  /**
   * HU-15 (D43): marca leídos los avisos `ORDER_CREATED` pendientes (Preparación abre el tablero) con
   * `POST /notifications/{id}/read` y los quita del contador. Un fallo se ignora: `unread` los traerá de nuevo.
   */
  async markOrderCreatedRead(): Promise<void> {
    const pending = this.#unread().filter((n) => n.type === 'ORDER_CREATED' && !this.#marking.has(n.id));
    if (pending.length === 0) {
      return;
    }
    pending.forEach((n) => this.#marking.add(n.id));
    const done = new Set<number>();
    await Promise.all(
      pending.map(async (n) => {
        try {
          await firstValueFrom(this.#http.post<void>(readNotificationUrl(n.id), null));
          done.add(n.id);
        } catch {
          // Se reintenta la próxima vez que se abra el tablero.
        } finally {
          this.#marking.delete(n.id);
        }
      }),
    );
    this.#unread.update((list) => list.filter((n) => !done.has(n.id)));
  }

  #remember(notices: readonly AppNotification[]): void {
    this.#recent.update((list) => {
      const known = new Set(list.map((n) => n.id));
      const merged = [...list, ...notices.filter((n) => !known.has(n.id))];
      return merged.sort((a, b) => b.id - a.id).slice(0, RECENT_LIMIT);
    });
  }

  #received(notification: AppNotification): void {
    this.#unread.update((list) => (list.some((n) => n.id === notification.id) ? list : [...list, notification]));
    this.#remember([notification]);
    if (notification.type === 'ORDER_CREATED') {
      // Preparación: toast sin vibración (D43); al tocarlo se abre la lista de avisos con el mensaje completo (HU-28).
      this.#toast.show(notification.message, 'info', TAPPABLE_TOAST_MS, () => this.requestPanel());
      return;
    }
    this.#toast.show(notification.message, 'ready');
    navigator.vibrate?.([...VIBRATION_PATTERN_MS]);
  }
}
