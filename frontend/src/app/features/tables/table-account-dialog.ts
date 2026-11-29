import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { AccountLine, Bill, OpenAccount } from '../billing/billing.model';
import { PayDialog } from '../billing/pay-dialog';
import { PaymentDone } from '../billing/payment-done';
import { CashService } from '../cash/cash.service';
import { OrderDialog, OrderTable } from '../orders/order-dialog';
import { TableAccountOrders } from './table-account-orders';
import { TABLE_STATUS_LABEL, TABLE_STATUS_PILL } from './table-status';
import { TableAccount } from './tables.model';
import { TablesService } from './tables.service';

export const EMPTY_TABLE_ACCOUNT = 'Aún no hay pedidos en esta mesa.';
export const SHIFT_CLOSED_FOR_PAYING = 'La caja está cerrada. El Administrador debe abrirla para cobrar.';

/** Cuenta por cobrar (misma forma que GET /billing/open-accounts, D46): ítems consolidados por producto y precio. */
export function openAccountOf(table: OrderTable, account: TableAccount): OpenAccount {
  const lines = new Map<string, AccountLine>();
  for (const item of account.orders.flatMap((o) => o.items)) {
    const key = `${item.productId}-${item.unitPrice}`;
    const line = lines.get(key);
    lines.set(key, {
      productId: item.productId,
      productName: item.productName,
      unitPrice: item.unitPrice,
      quantity: (line?.quantity ?? 0) + item.quantity,
      subtotal: (line?.subtotal ?? 0) + item.subtotal,
    });
  }
  return {
    tableId: table.id,
    tableNumber: table.number,
    ...(table.label ? { label: table.label } : {}),
    items: [...lines.values()],
    total: account.total,
    orderCount: account.orders.length,
    undeliveredOrders: account.orders.filter((o) => o.status !== 'DELIVERED').length,
  };
}

/** "Mesa disponible" / "1 pedido abierto" / "3 pedidos abiertos". */
export function accountSummary(count: number): string {
  if (!count) {
    return 'Mesa disponible';
  }
  return count === 1 ? '1 pedido abierto' : `${count} pedidos abiertos`;
}

/**
 * Cuenta de la mesa para el cajero y el administrador (LCV-HU-09): pedidos abiertos con ítems y total
 * (`GET /tables/{id}/account`) y "＋ Nuevo pedido", que abre el modal de pedido en modo `staff` con la mesa fija
 * (solo se elige el mesero). Tras crear el pedido vuelve a la cuenta al día y avisa con `changed`.
 */
@Component({
  selector: 'app-table-account-dialog',
  imports: [CdkTrapFocus, OrderDialog, PayDialog, PaymentDone, RouterLink, TableAccountOrders],
  templateUrl: './table-account-dialog.html',
  styleUrl: './table-account-dialog.scss',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class TableAccountDialog implements OnInit {
  readonly #tables = inject(TablesService);
  readonly #toast = inject(ToastService);
  readonly #cash = inject(CashService);
  readonly #auth = inject(AuthService);

  readonly table = input.required<OrderTable>();
  readonly closed = output<void>();
  /** Se creó un pedido en la mesa: la grilla debe refrescarse. */
  readonly changed = output<void>();

  protected readonly account = signal<TableAccount | null>(null);
  protected readonly loading = signal(true);
  /** El modal de pedido está a la vista (la cuenta se oculta mientras tanto). */
  protected readonly ordering = signal(false);
  /** Cobrar cuenta (HU-29): solo Administrador y Cajero, y solo con cuenta abierta. */
  protected readonly canPay = computed(() => {
    const role = this.#auth.role();
    return (role === 'ADMIN' || role === 'CASHIER') && !!this.account()?.orders.length;
  });
  protected readonly isAdmin = computed(() => this.#auth.role() === 'ADMIN');
  protected readonly shiftClosed = signal(false);
  protected readonly checkingShift = signal(false);
  protected readonly shiftClosedText = SHIFT_CLOSED_FOR_PAYING;
  /** Cuenta que se está cobrando en el modal de HU-17. */
  protected readonly paying = signal<OpenAccount | null>(null);
  /** Factura recién emitida: "Pago registrado" con "Imprimir factura". */
  protected readonly paid = signal<Bill | null>(null);
  protected readonly emptyText = EMPTY_TABLE_ACCOUNT;

  readonly #status = computed(() => (this.account()?.orders.length ? 'OCCUPIED' : 'FREE'));
  protected readonly statusLabel = computed(() => TABLE_STATUS_LABEL[this.#status()]);
  protected readonly statusPill = computed(() => TABLE_STATUS_PILL[this.#status()]);
  protected readonly summary = computed(() => {
    const count = this.account()?.orders.length ?? 0;
    return accountSummary(count);
  });

  #destroyed = false;

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.#destroyed = true));
  }

  ngOnInit(): void {
    void this.#load();
  }

  protected close(): void {
    this.closed.emit();
  }

  /** Escape cierra la cuenta; con el pedido abierto, lo cierra el propio modal de pedido. */
  protected onEscape(): void {
    if (!this.ordering() && !this.paying() && !this.paid()) {
      this.close();
    }
  }

  protected newOrder(): void {
    this.ordering.set(true);
  }

  protected closeOrder(): void {
    this.ordering.set(false);
  }

  protected onOrderCreated(): void {
    this.ordering.set(false);
    this.changed.emit();
    void this.#load();
  }

  /** Consulta el turno actual: con turno abierto abre el cobro de HU-17; sin turno avisa (CA2). */
  protected async pay(): Promise<void> {
    const account = this.account();
    if (!account || this.checkingShift()) {
      return;
    }
    this.checkingShift.set(true);
    try {
      const shift = await this.#cash.current();
      if (this.#destroyed) {
        return;
      }
      this.shiftClosed.set(shift === null);
      if (shift !== null) {
        this.paying.set(openAccountOf(this.table(), account));
      }
    } catch (e) {
      if (!this.#destroyed) {
        this.#toast.error(problemMessage(e));
      }
    } finally {
      this.checkingShift.set(false);
    }
  }

  protected onPaid(bill: Bill): void {
    this.paying.set(null);
    this.paid.set(bill);
    this.changed.emit();
  }

  /** 409: la mesa ya no tiene saldo o no hay turno; se cierra el cobro y se recarga la cuenta. */
  protected onStale(): void {
    this.paying.set(null);
    this.changed.emit();
    void this.#load();
  }

  protected onPaidClosed(): void {
    this.paid.set(null);
    this.close();
  }

  async #load(): Promise<void> {
    this.loading.set(true);
    try {
      const response = await this.#tables.account(this.table().id);
      if (!this.#destroyed) {
        this.account.set(response.account);
      }
    } catch (e) {
      if (!this.#destroyed) {
        this.#toast.error(problemMessage(e));
      }
    } finally {
      this.loading.set(false);
    }
  }
}
