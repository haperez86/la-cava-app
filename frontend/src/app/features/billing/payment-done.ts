import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, inject, input, output, signal } from '@angular/core';
import { ToastService } from '../../core/notifications/toast.service';
import { HtmlPrinter, PRINT_ERROR } from '../../core/print/print-html';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { billHtml } from './bill-ticket';
import { Bill } from './billing.model';
import { paymentMethodLabel } from './payment-method';

/**
 * "Pago registrado" tras cobrar (LCV-HU-18 CA1, D47): resumen de la factura con "Imprimir factura", que imprime la
 * tirilla de 80 mm en un iframe oculto (HtmlPrinter, D15), sin ventana emergente.
 */
@Component({
  selector: 'app-payment-done',
  imports: [CdkTrapFocus, CopCurrencyPipe],
  templateUrl: './payment-done.html',
  styleUrl: './payment-done.scss',
  host: { '(document:keydown.escape)': 'closed.emit()' },
})
export class PaymentDone {
  readonly #printer = inject(HtmlPrinter);
  readonly #toast = inject(ToastService);

  readonly bill = input.required<Bill>();
  readonly closed = output<void>();

  protected readonly methodLabel = paymentMethodLabel;
  protected readonly printing = signal(false);

  protected async print(): Promise<void> {
    this.printing.set(true);
    try {
      await this.#printer.print(billHtml(this.bill()));
    } catch {
      this.#toast.error(PRINT_ERROR);
    } finally {
      this.printing.set(false);
    }
  }
}
