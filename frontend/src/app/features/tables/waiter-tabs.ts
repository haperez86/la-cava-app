import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, computed, inject, signal } from '@angular/core';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { ToastService } from '../../core/notifications/toast.service';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { Order, ORDER_STATUS_LABEL, ORDER_STATUS_PILL } from '../orders/order.model';
import { OrderDialog, OrderTable } from '../orders/order-dialog';
import { OrdersService } from '../orders/orders.service';
import { OpenTabDialog, ticketText } from './open-tab-dialog';
import { TABLE_STAGE_LABEL, TABLE_STAGE_PILL, ordersLabel } from './table-status';
import { CustomerTab } from './tables.model';
import { TablesService } from './tables.service';

export const NO_TABS = 'No tienes cuentas abiertas. Abre una con el nombre del cliente.';
export const NO_TABS_STAFF = 'No hay cuentas abiertas. Abre una con el nombre del cliente.';
export const NO_TAB_ORDERS = 'Esta cuenta aún no tiene pedidos en curso.';

/** Etiqueta de la cuenta: "Nombre · Ticket N". */
export function tabLabel(tab: Pick<CustomerTab, 'customerName' | 'ticketNumber'>): string {
  return `${tab.customerName} · ${ticketText(tab.ticketNumber)}`;
}

/**
 * "Mis cuentas" del mesero (LCV-HU-37, D61/D65): cuentas de cliente abiertas (`GET /tables/tabs`) con nombre, ticket,
 * total y estado; "Abrir cuenta" pide el nombre y muestra el ticket (CA1). Desde una cuenta se agregan pedidos sin pase
 * QR y cada pedido propio tiene "Listo" (Pendiente o En preparación histórico) y "Entregado" (Listo) (CA2, D63).
 * Reemplaza a "Mis mesas" para el mesero: las mesas fijas y el escáner de QR ya no se muestran (CA3).
 *
 * LCV-HU-38 CA4 (D65): el Cajero y el Administrador usan esta misma vista como "Cuentas": todas las cuentas abiertas
 * (con o sin pedidos), los pedidos de cualquier mesero (`GET /tables/{id}/account`) con su estado como pill de solo
 * lectura (sin "Listo"/"Entregado": no aplican al Cajero y se mantiene igual para ambos), "Abrir cuenta" y "Agregar
 * pedido" eligiendo el mesero. Se refresca con `order-changed` (también al abrir una cuenta otro usuario).
 */
@Component({
  selector: 'app-waiter-tabs',
  imports: [CdkTrapFocus, CopCurrencyPipe, OpenTabDialog, OrderDialog],
  templateUrl: './waiter-tabs.html',
  styleUrl: './waiter-tabs.scss',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class WaiterTabs {
  readonly #tables = inject(TablesService);
  readonly #orders = inject(OrdersService);
  readonly #toast = inject(ToastService);
  readonly #auth = inject(AuthService);

  protected readonly tabs = signal<readonly CustomerTab[]>([]);
  readonly #mine = signal<readonly Order[]>([]);
  /** Pedidos de la cuenta abierta para Cajero/Administrador (`GET /tables/{id}/account`). */
  readonly #accountOrders = signal<readonly Order[]>([]);
  protected readonly loading = signal(false);
  /** Diálogo "Abrir cuenta" a la vista. */
  protected readonly opening = signal(false);
  /** Cuenta cuyo detalle (pedidos y acciones) está abierto. */
  protected readonly selectedId = signal<number | null>(null);
  /** El modal de pedido de la cuenta abierta está a la vista. */
  protected readonly ordering = signal(false);
  /** Pedidos con una acción en curso (evita el doble clic: un segundo `ready`/`deliver` daría 409). */
  protected readonly busy = signal<ReadonlySet<number>>(new Set());

  protected readonly waiterName = computed(() => this.#auth.user()?.fullName ?? '');
  /** HU-38: Cajero y Administrador ven todas las cuentas y no marcan Listo/Entregado. */
  protected readonly isStaff = computed(() => this.#auth.role() === 'ADMIN' || this.#auth.role() === 'CASHIER');
  protected readonly emptyText = computed(() => (this.isStaff() ? NO_TABS_STAFF : NO_TABS));
  protected readonly noOrdersText = NO_TAB_ORDERS;
  protected readonly label = tabLabel;
  protected readonly ticket = ticketText;
  protected readonly ordersLabel = ordersLabel;
  protected readonly stageLabel = TABLE_STAGE_LABEL;
  protected readonly stagePill = TABLE_STAGE_PILL;
  protected readonly statusLabel = ORDER_STATUS_LABEL;
  protected readonly statusPill = ORDER_STATUS_PILL;

  protected readonly selected = computed(() => this.tabs().find((t) => t.id === this.selectedId()) ?? null);
  /** Dato para el modal de pedido: la cuenta como "mesa" sin pase QR. */
  protected readonly orderTarget = computed<OrderTable | null>(() => {
    const tab = this.selected();
    return tab ? { id: tab.id, number: 0, label: tabLabel(tab) } : null;
  });
  /**
   * Pedidos de la cuenta abierta (HU-40 CA2). Cajero y Administrador ven todos (`GET /tables/{id}/account`). El mesero
   * ve los propios en curso (`GET /orders/mine`, con acciones) y sus pedidos entregados de la cuenta (solo lectura,
   * del mismo `account`); nunca los de otro mesero.
   */
  protected readonly selectedOrders = computed(() => {
    if (this.isStaff()) {
      return this.#accountOrders();
    }
    const mine = this.#mine().filter((o) => o.tableId === this.selectedId());
    const mineIds = new Set(mine.map((o) => o.id));
    const userId = this.#auth.user()?.id;
    const delivered = this.#accountOrders().filter(
      (o) => o.status === 'DELIVERED' && o.waiterId === userId && !mineIds.has(o.id),
    );
    return [...mine, ...delivered].sort((a, b) => a.id - b.id);
  });

  constructor() {
    void this.load();
    // HU-13 CA2: tras una caída del canal SSE los datos pueden estar viejos.
    refreshOnReconnect(() => void this.load());
    // HU-15 CA2: se actualiza solo ante `order-changed`, sin recargar la página.
    refreshOnOrderChange(() => void this.load());
  }

  protected openDialog(): void {
    this.opening.set(true);
  }

  protected closeDialog(): void {
    this.opening.set(false);
  }

  /** CA1: la cuenta nueva aparece en la lista de inmediato. */
  protected onTabCreated(): void {
    void this.load();
  }

  /** "Agregar pedido" desde el ticket recién asignado. */
  protected onAddOrderToNewTab(tab: CustomerTab): void {
    this.opening.set(false);
    this.#accountOrders.set([]);
    this.selectedId.set(tab.id);
    this.ordering.set(true);
  }

  protected openTab(tab: CustomerTab): void {
    this.#accountOrders.set([]);
    this.selectedId.set(tab.id);
    if (this.isStaff()) {
      void this.load();
    } else {
      void this.#loadAccount(tab.id);
    }
  }

  protected closeTab(): void {
    this.ordering.set(false);
    this.selectedId.set(null);
  }

  protected startOrder(): void {
    this.ordering.set(true);
  }

  protected closeOrder(): void {
    this.ordering.set(false);
  }

  /** Escape cierra el diálogo que esté arriba; los modales de pedido y de apertura se cierran solos. */
  protected onEscape(): void {
    if (!this.ordering() && !this.opening()) {
      this.closeTab();
    }
  }

  protected onOrderCreated(): void {
    this.ordering.set(false);
    void this.load();
  }

  protected isBusy(order: Order): boolean {
    return this.busy().has(order.id);
  }

  /** "Listo" (CA2, D63): `PENDING → READY`; también `IN_PREPARATION → READY` en pedidos históricos. */
  protected markReady(order: Order): Promise<void> {
    return this.#act(order, () => this.#orders.ready(order.id));
  }

  /** "Entregado" (CA2): `READY → DELIVERED`. */
  protected markDelivered(order: Order): Promise<void> {
    return this.#act(order, () => this.#orders.deliver(order.id));
  }

  protected canMarkReady(order: Order): boolean {
    return order.status === 'PENDING' || order.status === 'IN_PREPARATION';
  }

  async #act(order: Order, action: () => Promise<Order>): Promise<void> {
    if (this.isBusy(order)) {
      return;
    }
    this.busy.update((set) => new Set(set).add(order.id));
    try {
      await action();
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.busy.update((set) => {
        const next = new Set(set);
        next.delete(order.id);
        return next;
      });
    }
    await this.load();
  }

  /** HU-40 CA2: solo la cuenta abierta (el mesero ya tiene sus pedidos en `#mine`). */
  async #loadAccount(id: number): Promise<void> {
    try {
      this.#accountOrders.set((await this.#tables.account(id)).account.orders);
    } catch (e) {
      this.#toast.error(problemMessage(e));
    }
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    try {
      const staff = this.isStaff();
      const selected = this.selectedId();
      const [tabs, mine, account] = await Promise.all([
        this.#tables.tabs(),
        staff ? Promise.resolve([]) : this.#orders.mine(),
        selected !== null ? this.#tables.account(selected) : Promise.resolve(null),
      ]);
      this.tabs.set(tabs);
      this.#mine.set(mine);
      if (account) {
        this.#accountOrders.set(account.account.orders);
      }
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.loading.set(false);
    }
  }
}
