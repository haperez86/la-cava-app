import { Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange } from '../../core/notifications/sse-client';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { Page } from '../../shared/http/page';
import { Pagination } from '../../shared/pagination/pagination';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { ReconciledMethod, ReconciliationBill } from './cash.model';
import { CashService } from './cash.service';

export const BILLS_PAGE_SIZE = 10;
export const NO_METHOD_BILLS = 'El turno no tiene facturas por este medio.';

/**
 * Facturas del turno de un medio (datáfono, transferencias, Nequi o Daviplata), de la más reciente a la más antigua y paginadas, para
 * revisarlas una por una contra el cierre de lote o el extracto del banco (CA4 de HU-32, D55). Muestra la aprobación
 * del datáfono o la referencia de la transferencia.
 */
@Component({
  selector: 'app-reconciliation-bills',
  imports: [CopCurrencyPipe, Pagination],
  templateUrl: './reconciliation-bills.html',
  styleUrl: './reconciliation-bills.scss',
})
export class ReconciliationBills {
  readonly #service = inject(CashService);

  readonly sessionId = input.required<number>();
  readonly method = input.required<ReconciledMethod>();
  /** S14: facturas de las transferencias históricas (solo con `method = TRANSFER`). */
  readonly legacy = input(false);
  readonly label = input.required<string>();
  readonly closed = output<void>();

  protected readonly pageSize = BILLS_PAGE_SIZE;
  protected readonly emptyText = NO_METHOD_BILLS;
  protected readonly formatTime = formatBusinessDateTime;
  protected readonly page = signal(0);
  protected readonly data = signal<Page<ReconciliationBill> | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');

  constructor() {
    effect(() => {
      const id = this.sessionId();
      const method = this.method();
      const legacy = this.legacy();
      const page = this.page();
      untracked(() => void this.load(id, method, page, legacy));
    });
    refreshOnOrderChange(() => void this.load(this.sessionId(), this.method(), this.page(), this.legacy()));
  }

  protected detailOf(bill: ReconciliationBill): string {
    return (this.method() === 'CARD' ? bill.approvalCode : bill.transferReference) || '—';
  }

  private async load(id: number, method: ReconciledMethod, page: number, legacy: boolean): Promise<void> {
    this.loadError.set('');
    try {
      this.data.set(await this.#service.reconciliationBills(id, method, page, BILLS_PAGE_SIZE, legacy));
    } catch (e) {
      this.loadError.set(problemMessage(e, 'No se pudieron cargar las facturas del turno.'));
    } finally {
      this.loading.set(false);
    }
  }
}
