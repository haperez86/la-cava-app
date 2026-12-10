import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { ToastService } from '../../core/notifications/toast.service';
import { HtmlPrinter, PRINT_ERROR } from '../../core/print/print-html';
import { businessToday, formatBusinessDateTime, formatIsoDate } from '../../shared/dates/business-date';
import { dateRangeError } from '../../shared/dates/date-range';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { billHtml } from './bill-ticket';
import { BillSummary } from './billing.model';
import { paymentMethodLabel } from './payment-method';
import { BillingService } from './billing.service';

export const NO_BILLS_TODAY = 'Aún no hay facturas emitidas hoy.';
export const NO_BILLS_PERIOD = 'No hay facturas emitidas en el periodo seleccionado.';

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

  /** Desde/Hasta ('AAAA-MM-DD', fecha de emisión en hora de Bogotá): al entrar, solo hoy. */
  protected readonly from = signal(businessToday());
  protected readonly to = signal(businessToday());
  protected readonly rangeError = computed(() => dateRangeError(this.from(), this.to(), true));
  protected readonly isToday = computed(() => {
    const today = businessToday();
    return this.from() === today && this.to() === today;
  });
  protected readonly title = computed(() => {
    if (this.isToday()) {
      return 'Facturas emitidas hoy';
    }
    return this.from() === this.to()
      ? `Facturas emitidas el ${formatIsoDate(this.from())}`
      : `Facturas emitidas del ${formatIsoDate(this.from())} al ${formatIsoDate(this.to())}`;
  });
  protected readonly emptyText = computed(() => (this.isToday() ? NO_BILLS_TODAY : NO_BILLS_PERIOD));
  protected readonly finalConsumer = 'Consumidor final';
  protected readonly hourOf = (iso: string): string => formatBusinessDateTime(iso).split(' ')[1] ?? '';
  protected readonly methodLabel = paymentMethodLabel;
  protected readonly bills = signal<readonly BillSummary[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  /** Número de la factura que se está preparando para imprimir. */
  protected readonly printing = signal<string | null>(null);

  #loadId = 0;

  constructor() {
    effect(() => {
      this.reloadKey();
      untracked(() => void this.load());
    });
    refreshOnReconnect(() => void this.load());
    refreshOnOrderChange(() => void this.load());
  }

  protected onFrom(value: string): void {
    this.from.set(value);
    void this.load();
  }

  protected onTo(value: string): void {
    this.to.set(value);
    void this.load();
  }

  protected resetToToday(): void {
    this.from.set(businessToday());
    this.to.set(businessToday());
    void this.load();
  }

  async load(): Promise<void> {
    if (this.rangeError()) {
      return;
    }
    const id = ++this.#loadId;
    const today = this.isToday();
    this.loadError.set('');
    try {
      const bills = await this.#service.billsBetween(this.from(), this.to());
      if (id !== this.#loadId) {
        return;
      }
      this.bills.set(bills);
      if (today) {
        this.billsChange.emit(bills);
      }
    } catch (e) {
      if (id === this.#loadId) {
        this.loadError.set(problemMessage(e, 'No se pudieron cargar las facturas.'));
      }
      return;
    } finally {
      if (id === this.#loadId) {
        this.loading.set(false);
      }
    }
    if (!today) {
      await this.#emitToday(id);
    }
  }

  /** Las tarjetas de Caja ("Facturas hoy", "Cobrado hoy") siguen siendo del día actual aunque se consulte otro rango. */
  async #emitToday(id: number): Promise<void> {
    try {
      const todays = await this.#service.billsToday();
      if (id === this.#loadId) {
        this.billsChange.emit(todays);
      }
    } catch {
      // Las tarjetas conservan su último valor; el listado ya mostró su resultado.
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
