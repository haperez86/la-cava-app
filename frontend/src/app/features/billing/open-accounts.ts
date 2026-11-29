import { Component, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { OrderTable } from '../orders/order-dialog';
import { TableAccountDialog } from '../tables/table-account-dialog';
import { Bill, OpenAccount, accountLabel } from './billing.model';
import { BillingService } from './billing.service';
import { PayDialog } from './pay-dialog';
import { PaymentDone } from './payment-done';

export const NO_OPEN_ACCOUNTS = 'No hay cuentas pendientes.';
export const SHIFT_REQUIRED = 'La caja no está abierta. Ábrela para poder cobrar.';
/** HU-30 (D52): el Cajero no abre la caja; la abre el Administrador. */
export const SHIFT_CLOSED_FOR_CASHIER = 'La caja está cerrada. El Administrador debe abrirla para cobrar.';

/** "N sin entregar" (CA2): pedidos de la cuenta que aún no se entregaron. */
export function undeliveredText(count: number): string {
  return `${count} sin entregar`;
}

/**
 * "Cuentas por cobrar" de `/caja` (HU-33: "Ver detalle completo" abre el detalle de la mesa) (LCV-HU-17, D46): una tarjeta por mesa con los ítems consolidados, el total y la
 * advertencia "N sin entregar", y el modal de cobro. Sin turno abierto no se puede cobrar y se ofrece abrirlo (CA1).
 * Se refresca ante `order-changed` (D43) y al reconectar el canal SSE.
 */
@Component({
  selector: 'app-open-accounts',
  imports: [PayDialog, PaymentDone, CopCurrencyPipe, RouterLink, TableAccountDialog],
  templateUrl: './open-accounts.html',
  styleUrl: './open-accounts.scss',
})
export class OpenAccounts {
  readonly #service = inject(BillingService);

  /** Hay un turno de caja abierto. */
  readonly shiftOpen = input.required<boolean>();
  /** Quien puede abrir el turno (solo el Administrador, D52); si no, el aviso no enlaza al Arqueo de caja. */
  readonly canOpenShift = input(true);
  /** Se cobró (o la cuenta ya no era cobrable): el padre refresca el resumen del turno. */
  readonly changed = output<void>();
  /** Cuentas cargadas: la página de Caja arma "Cuentas abiertas" y "Total por cobrar" con ellas (HU-33 CA2). */
  readonly accountsChange = output<readonly OpenAccount[]>();

  protected readonly emptyText = NO_OPEN_ACCOUNTS;
  protected readonly shiftRequired = SHIFT_REQUIRED;
  protected readonly shiftClosedForCashier = SHIFT_CLOSED_FOR_CASHIER;
  protected readonly undeliveredText = undeliveredText;
  protected readonly labelOf = accountLabel;
  protected readonly accounts = signal<readonly OpenAccount[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  /** Cuenta que se está cobrando en el modal. */
  protected readonly paying = signal<OpenAccount | null>(null);
  /** Mesa cuyo detalle completo está abierto ("Ver detalle completo", HU-33 CA2). */
  protected readonly detail = signal<OrderTable | null>(null);
  /** Factura recién emitida: "Pago registrado" con "Imprimir factura" (HU-18 CA1). */
  protected readonly paid = signal<Bill | null>(null);

  constructor() {
    void this.load();
    refreshOnReconnect(() => void this.load());
    // D43 / D46: otro usuario cobra, entrega o cancela y la lista se actualiza sola.
    refreshOnOrderChange(() => void this.load());
  }

  async load(): Promise<void> {
    this.loadError.set('');
    try {
      this.accounts.set(await this.#service.openAccounts());
      this.accountsChange.emit(this.accounts());
    } catch (e) {
      this.loadError.set(problemMessage(e, 'No se pudieron cargar las cuentas por cobrar.'));
    } finally {
      this.loading.set(false);
    }
  }

  protected openDetail(account: OpenAccount): void {
    this.detail.set({ id: account.tableId, number: account.tableNumber, label: accountLabel(account) });
  }

  /** Un cambio hecho desde el detalle (cobro o pedido nuevo): se recarga la lista y el padre el turno. */
  protected onDetailChanged(): void {
    this.changed.emit();
    void this.load();
  }

  protected onPaid(bill: Bill): void {
    this.paying.set(null);
    this.paid.set(bill);
    this.changed.emit();
    void this.load();
  }

  /** 409: la mesa ya no tiene saldo o no hay turno; se cierra el modal y se recarga. */
  protected onStale(): void {
    this.paying.set(null);
    this.changed.emit();
    void this.load();
  }
}
