import { Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { ToastService } from '../../core/notifications/toast.service';
import { HtmlPrinter, PRINT_ERROR } from '../../core/print/print-html';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { billHtml } from './bill-ticket';
import { BillSummary } from './billing.model';
import { paymentMethodLabel } from './payment-method';
import { BillingService } from './billing.service';

export const NO_BILLS_TODAY = 'Aún no hay facturas emitidas hoy.';

/**
 * "Facturas emitidas hoy" de `/caja` (LCV-HU-18 CA3, D47; tabla con "Imprimir" en HU-33 CA3): tabla del día; "Imprimir" pide la factura
 * completa y la imprime en tirilla de 80 mm. Se recarga al cambiar `reloadKey` (tras un cobro), ante `order-changed`
 * y al reconectar el canal SSE.
 */
@Component({
  selector: 'app-issued-bills',
  imports: [CopCurrencyPipe],
  templateUrl: './issued-bills.html',
  styleUrl: './issued-bills.scss',
})
export class IssuedBills {
  readonly #service = inject(BillingService);
  readonly #printer = inject(HtmlPrinter);
  readonly #toast = inject(ToastService);

  /** El padre la incrementa tras un cobro para recargar la lista. */
  readonly reloadKey = input(0);

  /** Facturas de hoy cargadas: la página de Caja arma "Facturas hoy" y "Cobrado hoy" con ellas (HU-33 CA2). */
  readonly billsChange = output<readonly BillSummary[]>();

  protected readonly emptyText = NO_BILLS_TODAY;
  protected readonly finalConsumer = 'Consumidor final';
  protected readonly hourOf = (iso: string): string => formatBusinessDateTime(iso).split(' ')[1] ?? '';
  protected readonly methodLabel = paymentMethodLabel;
  protected readonly bills = signal<readonly BillSummary[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  /** Número de la factura que se está preparando para imprimir. */
  protected readonly printing = signal<string | null>(null);

  constructor() {
    effect(() => {
      this.reloadKey();
      untracked(() => void this.load());
    });
    refreshOnReconnect(() => void this.load());
    refreshOnOrderChange(() => void this.load());
  }

  async load(): Promise<void> {
    this.loadError.set('');
    try {
      this.bills.set(await this.#service.billsToday());
      this.billsChange.emit(this.bills());
    } catch (e) {
      this.loadError.set(problemMessage(e, 'No se pudieron cargar las facturas de hoy.'));
    } finally {
      this.loading.set(false);
    }
  }

  protected async reprint(number: string): Promise<void> {
    this.printing.set(number);
    try {
      const bill = await this.#service.bill(number);
      await this.#printer.print(billHtml(bill));
    } catch (e) {
      this.#toast.error(problemMessage(e, PRINT_ERROR));
    } finally {
      this.printing.set(null);
    }
  }
}
