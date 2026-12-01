import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { problemMessage } from '../../core/http/problem';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { DEFAULT_PAGE_SIZE, Pagination } from '../../shared/pagination/pagination';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import {
  CASH_RESULT_LABELS,
  CashHistoryMovement,
  CashMovementType,
  CashSessionDetail,
  CashSessionStatus,
  CashSessionSummary,
  RECONCILIATION_STATUS_LABELS,
  billedMethodLabel,
  reconciliationKey,
  reconciliationLabel,
} from './cash.model';
import { CashService } from './cash.service';

export const HISTORY_PAGE_SIZE = DEFAULT_PAGE_SIZE;
export const RANGE_INVALID = 'La fecha inicial no puede ser posterior a la fecha final.';

type HistoryTab = 'sessions' | 'movements';

/**
 * Historial de caja `/arqueo/historial` (S16, solo lectura, solo Administrador): turnos con su resultado, observaciones y
 * cuentas que quedaron abiertas; el detalle de un turno (movimientos, conteo, conciliación por medio) y los movimientos
 * de caja de todos los turnos. Los movimientos son inmutables: aquí no se edita ni se borra nada.
 */
@Component({
  selector: 'app-cash-history',
  imports: [Pagination, CopCurrencyPipe, RouterLink],
  templateUrl: './cash-history.html',
  styleUrl: './cash-history.scss',
})
export class CashHistory {
  readonly #service = inject(CashService);

  protected readonly pageSize = HISTORY_PAGE_SIZE;
  protected readonly resultLabels = CASH_RESULT_LABELS;
  protected readonly statusLabels = RECONCILIATION_STATUS_LABELS;
  protected readonly formatTime = formatBusinessDateTime;
  protected readonly methodLabel = billedMethodLabel;
  protected readonly reconLabel = reconciliationLabel;
  protected readonly reconKey = reconciliationKey;
  protected readonly rangeInvalidText = RANGE_INVALID;
  protected readonly tab = signal<HistoryTab>('sessions');

  // Turnos
  protected readonly status = signal<CashSessionStatus | ''>('');
  protected readonly from = signal('');
  protected readonly to = signal('');
  protected readonly page = signal(0);
  protected readonly rows = signal<readonly CashSessionSummary[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(false);
  protected readonly error = signal('');
  protected readonly detail = signal<CashSessionDetail | null>(null);
  protected readonly detailLoading = signal(false);
  protected readonly detailError = signal('');
  protected readonly selectedId = signal<number | null>(null);

  // Movimientos
  protected readonly mFrom = signal('');
  protected readonly mTo = signal('');
  protected readonly mType = signal<CashMovementType | ''>('');
  protected readonly mSession = signal('');
  protected readonly mPage = signal(0);
  protected readonly mRows = signal<readonly CashHistoryMovement[]>([]);
  protected readonly mTotal = signal(0);
  protected readonly mLoading = signal(false);
  protected readonly mError = signal('');

  protected readonly invalidRange = computed(() => !!this.from() && !!this.to() && this.from() > this.to());
  protected readonly mInvalidRange = computed(() => !!this.mFrom() && !!this.mTo() && this.mFrom() > this.mTo());
  /** Detalle del turno sin los renglones de conteo en cero. */
  protected readonly detailCounts = computed(
    () => this.detail()?.session.counts.filter((c) => c.quantity > 0) ?? [],
  );

  #requestId = 0;
  #movementsRequestId = 0;
  #detailRequestId = 0;

  constructor() {
    void this.loadSessions();
  }

  protected selectTab(tab: HistoryTab): void {
    this.tab.set(tab);
    if (tab === 'movements' && this.mRows().length === 0 && !this.mLoading() && !this.mError()) {
      void this.loadMovements();
    }
  }

  // ---------- turnos ----------

  protected onStatus(value: string): void {
    this.status.set(value === 'OPEN' || value === 'CLOSED' ? value : '');
    this.#firstPage();
  }

  protected onFrom(value: string): void {
    this.from.set(value);
    this.#firstPage();
  }

  protected onTo(value: string): void {
    this.to.set(value);
    this.#firstPage();
  }

  protected onPage(page: number): void {
    this.page.set(page);
    void this.loadSessions();
  }

  #firstPage(): void {
    this.page.set(0);
    if (!this.invalidRange()) {
      void this.loadSessions();
    }
  }

  protected async loadSessions(): Promise<void> {
    const id = ++this.#requestId;
    this.loading.set(true);
    this.error.set('');
    try {
      const result = await this.#service.sessions(
        { status: this.status(), from: this.from(), to: this.to() },
        this.page(),
        this.pageSize,
      );
      if (id !== this.#requestId) {
        return;
      }
      this.rows.set(result.content);
      this.total.set(result.totalElements);
    } catch (e) {
      if (id === this.#requestId) {
        this.error.set(problemMessage(e, 'No se pudo cargar el historial de turnos.'));
      }
    } finally {
      if (id === this.#requestId) {
        this.loading.set(false);
      }
    }
  }

  protected async openDetail(session: CashSessionSummary): Promise<void> {
    const id = ++this.#detailRequestId;
    this.selectedId.set(session.id);
    this.detail.set(null);
    this.detailError.set('');
    this.detailLoading.set(true);
    try {
      const detail = await this.#service.sessionDetail(session.id);
      if (id === this.#detailRequestId) {
        this.detail.set(detail);
      }
    } catch (e) {
      if (id === this.#detailRequestId) {
        this.detailError.set(problemMessage(e, 'No se pudo cargar el detalle del turno.'));
      }
    } finally {
      if (id === this.#detailRequestId) {
        this.detailLoading.set(false);
      }
    }
  }

  protected closeDetail(): void {
    this.#detailRequestId++;
    this.selectedId.set(null);
    this.detail.set(null);
    this.detailError.set('');
    this.detailLoading.set(false);
  }

  /** Enter o Espacio sobre la fila (no sobre un control interno) abre el detalle. */
  protected onRowKey(session: CashSessionSummary, event: Event): void {
    if (event.target !== event.currentTarget) {
      return;
    }
    event.preventDefault();
    void this.openDetail(session);
  }

  // ---------- movimientos ----------

  protected onMFrom(value: string): void {
    this.mFrom.set(value);
    this.#mFirstPage();
  }

  protected onMTo(value: string): void {
    this.mTo.set(value);
    this.#mFirstPage();
  }

  protected onMType(value: string): void {
    this.mType.set(value === 'IN' || value === 'OUT' ? value : '');
    this.#mFirstPage();
  }

  protected onMSession(value: string): void {
    this.mSession.set(value.trim());
    this.#mFirstPage();
  }

  protected onMPage(page: number): void {
    this.mPage.set(page);
    void this.loadMovements();
  }

  #mFirstPage(): void {
    this.mPage.set(0);
    if (!this.mInvalidRange()) {
      void this.loadMovements();
    }
  }

  protected async loadMovements(): Promise<void> {
    const id = ++this.#movementsRequestId;
    this.mLoading.set(true);
    this.mError.set('');
    const sessionId = Number(this.mSession());
    try {
      const result = await this.#service.movementHistory(
        {
          from: this.mFrom(),
          to: this.mTo(),
          type: this.mType(),
          sessionId: this.mSession() && Number.isInteger(sessionId) && sessionId > 0 ? sessionId : null,
        },
        this.mPage(),
        this.pageSize,
      );
      if (id !== this.#movementsRequestId) {
        return;
      }
      this.mRows.set(result.content);
      this.mTotal.set(result.totalElements);
    } catch (e) {
      if (id === this.#movementsRequestId) {
        this.mError.set(problemMessage(e, 'No se pudo cargar el historial de movimientos.'));
      }
    } finally {
      if (id === this.#movementsRequestId) {
        this.mLoading.set(false);
      }
    }
  }
}
