import { Component, ElementRef, computed, effect, inject, input, model, signal, untracked, viewChild } from '@angular/core';
import { Router } from '@angular/router';
import { orderAccount } from '../../features/orders/order-account';
import { OrdersService } from '../../features/orders/orders.service';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { AppNotification } from '../notifications/notification.model';
import { Icon } from '../../shared/icons/icon';
import { problemMessage } from '../http/problem';
import { NotificationService } from '../notifications/notification.service';
import { ToastService } from '../notifications/toast.service';

export const BELL_PANEL_TITLE = 'Pedidos por recoger';
export const BELL_EMPTY = 'No tienes pedidos listos por recoger.';
export const KITCHEN_PANEL_TITLE = 'Avisos de pedidos';
export const KITCHEN_EMPTY = 'No hay avisos de pedidos nuevos.';
export const CASHIER_PANEL_TITLE = 'Cuentas por cobrar';
export const CASHIER_EMPTY = 'No hay cuentas listas para cobrar.';

/**
 * Campana del mesero (LCV-HU-27): al tocarla abre un panel (hoja inferior en móvil) con sus pedidos listos para
 * recoger (avisos `ORDER_READY` sin leer: número de pedido y mesa). "Entregado" reutiliza `POST /orders/{id}/deliver`
 * (el backend marca leídos sus avisos) y recarga `GET /notifications/unread`, así el contador baja. El contador
 * también sube por SSE porque sale del mismo servicio de avisos (HU-14).
 *
 * HU-28: con `kind="kitchen"` es la campana de Preparación: lista los avisos de pedido nuevo (`ORDER_CREATED`) con el
 * mensaje completo, la hora y la mesa; tocar uno lo marca leído y lleva al tablero. Un toque a un toast de aviso
 * abre esta misma lista.
 *
 * HU-38: con `kind="cashier"` (Cajero y Administrador) lista los avisos "Cuenta lista para cobrar · …" (llegan como
 * `ORDER_READY` sin leer: el backend los marca leídos al cobrar); tocar uno lo marca leído y lleva a Caja.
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
  readonly #router = inject(Router);
  readonly #orders = inject(OrdersService);

  /** `waiter`: pedidos por recoger (HU-27). `kitchen`: avisos de pedido nuevo (HU-28). `cashier`: cuentas listas (HU-38). */
  readonly kind = input<'waiter' | 'kitchen' | 'cashier'>('waiter');

  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');
  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  protected readonly isKitchen = computed(() => this.kind() === 'kitchen');
  protected readonly isCashier = computed(() => this.kind() === 'cashier');
  protected readonly title = computed(() =>
    this.isKitchen() ? KITCHEN_PANEL_TITLE : this.isCashier() ? CASHIER_PANEL_TITLE : BELL_PANEL_TITLE,
  );
  protected readonly emptyText = computed(() =>
    this.isKitchen() ? KITCHEN_EMPTY : this.isCashier() ? CASHIER_EMPTY : BELL_EMPTY,
  );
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

  /** HU-28: avisos de pedido nuevo de la sesión, también los que el tablero ya marcó leídos. */
  protected readonly created = computed(() => this.#notifications.recent().filter((n) => n.type === 'ORDER_CREATED'));

  /** HU-38: avisos "Cuenta lista para cobrar" sin leer, el más reciente primero. */
  protected readonly accountsReady = computed(() =>
    this.#notifications
      .unread()
      .filter((n) => n.type === 'ORDER_READY')
      .slice()
      .sort((a, b) => b.id - a.id),
  );

  /** El contador es la lista deduplicada: un aviso reenviado no cuenta dos veces. */
  protected readonly count = computed(() =>
    this.isKitchen()
      ? this.#notifications.unread().filter((n) => n.type === 'ORDER_CREATED').length
      : this.isCashier()
        ? this.accountsReady().length
        : this.ready().length,
  );

  protected readonly label = computed(() => {
    const n = this.count();
    return n === 0 ? 'Avisos: ninguno sin leer' : `Avisos: ${n} sin leer`;
  });

  constructor() {
    // HU-28: un toque a un toast de aviso abre la lista (solo Preparación).
    let seen = this.#notifications.panelRequests();
    effect(() => {
      const requests = this.#notifications.panelRequests();
      if (requests !== seen) {
        seen = requests;
        if (untracked(() => this.isKitchen() && !this.open())) {
          untracked(() => this.toggle());
        }
      }
    });
  }

  /** Cuentas de cliente (`tableNumber` 0): etiqueta por pedido, una consulta por orderId. Ausente = cargando o fallida. */
  protected readonly accountLabels = signal<ReadonlyMap<number, string>>(new Map());
  readonly #requested = new Set<number>();

  /** Texto de la píldora de cuenta; `null` (oculta) mientras no se conozca: nunca «Mesa 0». */
  protected account(n: AppNotification): string | null {
    if (n.tableNumber > 0) {
      return `Mesa ${n.tableNumber}`;
    }
    this.requestAccount(n.orderId);
    return this.accountLabels().get(n.orderId) ?? null;
  }

  private requestAccount(orderId: number): void {
    if (this.#requested.has(orderId)) {
      return;
    }
    this.#requested.add(orderId);
    this.#orders
      .get(orderId)
      .then((order) => {
        const label = orderAccount(order).label;
        this.accountLabels.update((map) => new Map(map).set(orderId, label));
      })
      .catch(() => undefined);
  }

  protected time(value: string): string {
    return formatBusinessDateTime(value);
  }

  /** HU-28: tocar un aviso lo marca leído y lleva al tablero (Preparación) o a Caja (HU-38). */
  protected async openNotice(id: number): Promise<void> {
    this.close();
    void this.#router.navigateByUrl(this.isCashier() ? '/caja' : '/preparacion');
    await this.#notifications.markRead(id);
  }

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
