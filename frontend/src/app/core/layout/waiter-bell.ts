import { Component, ElementRef, computed, inject, model, signal, viewChild } from '@angular/core';
import { Icon } from '../../shared/icons/icon';
import { problemMessage } from '../http/problem';
import { NotificationService } from '../notifications/notification.service';
import { ToastService } from '../notifications/toast.service';

export const BELL_PANEL_TITLE = 'Pedidos por recoger';
export const BELL_EMPTY = 'No tienes pedidos listos por recoger.';

/**
 * Campana del mesero (LCV-HU-27): al tocarla abre un panel (hoja inferior en móvil) con sus pedidos listos para
 * recoger (avisos `ORDER_READY` sin leer: número de pedido y mesa). "Entregado" reutiliza `POST /orders/{id}/deliver`
 * (el backend marca leídos sus avisos) y recarga `GET /notifications/unread`, así el contador baja. El contador
 * también sube por SSE porque sale del mismo servicio de avisos (HU-14).
 */
@Component({
  selector: 'app-waiter-bell',
  imports: [Icon],
  templateUrl: './waiter-bell.html',
  styleUrl: './waiter-bell.scss',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'onEscape()',
  },
})
export class WaiterBell {
  readonly #host = inject<ElementRef<HTMLElement>>(ElementRef);
  readonly #notifications = inject(NotificationService);
  readonly #toast = inject(ToastService);

  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');
  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  protected readonly title = BELL_PANEL_TITLE;
  protected readonly emptyText = BELL_EMPTY;
  /** Hoja abierta: el shell lo lee para elevar la topbar solo mientras está abierta (`[(open)]`). */
  readonly open = model(false);
  protected readonly busy = signal<ReadonlySet<number>>(new Set());

  /** Un pedido por aviso listo (un reenvío de aviso no duplica la fila). */
  protected readonly ready = computed(() => {
    const seen = new Set<number>();
    return this.#notifications
      .unread()
      .filter((n) => n.type === 'ORDER_READY')
      .filter((n) => (seen.has(n.orderId) ? false : (seen.add(n.orderId), true)));
  });

  /** El contador es la lista deduplicada: un aviso reenviado no cuenta dos veces. */
  protected readonly count = computed(() => this.ready().length);

  protected readonly label = computed(() => {
    const n = this.count();
    return n === 0 ? 'Avisos: ninguno sin leer' : `Avisos: ${n} sin leer`;
  });

  protected toggle(): void {
    if (this.open()) {
      this.close(true);
      return;
    }
    this.open.set(true);
    queueMicrotask(() => this.panel()?.nativeElement.focus());
  }

  close(restoreFocus = false): void {
    if (!this.open()) {
      return;
    }
    this.open.set(false);
    if (restoreFocus) {
      this.trigger()?.nativeElement.focus();
    }
  }

  onEscape(): void {
    this.close(true);
  }

  onDocumentClick(event: Event): void {
    if (this.open() && !this.#host.nativeElement.contains(event.target as Node)) {
      this.close();
    }
  }

  protected isBusy(orderId: number): boolean {
    return this.busy().has(orderId);
  }

  /** CA2: `READY → DELIVERED`; luego se recargan los avisos pendientes y el contador se actualiza. */
  protected async deliver(orderId: number): Promise<void> {
    if (this.isBusy(orderId)) {
      return;
    }
    this.busy.update((set) => new Set(set).add(orderId));
    try {
      await this.#notifications.deliverOrder(orderId);
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.busy.update((set) => {
        const next = new Set(set);
        next.delete(orderId);
        return next;
      });
    }
    // Al entregar el último pedido el botón desaparece: el foco pasa al panel para no perderlo.
    if (this.open() && this.ready().length === 0) {
      this.panel()?.nativeElement.focus();
    }
  }
}
