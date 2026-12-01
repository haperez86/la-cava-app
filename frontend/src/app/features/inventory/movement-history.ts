import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { DEFAULT_PAGE_SIZE, Pagination } from '../../shared/pagination/pagination';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import {
  Movement,
  MovementFilterOption,
  MovementSummary,
  movementFilterOptions,
  movementLabel,
  movementNote,
  movementOriginLabel,
  movementTone,
  quantityTone,
  signedQuantity,
} from './inventory.model';
import { InventoryService } from './inventory.service';

export const MOVEMENT_HISTORY_PAGE_SIZE = DEFAULT_PAGE_SIZE;

@Component({
  selector: 'app-movement-history',
  imports: [Pagination, CdkTrapFocus],
  templateUrl: './movement-history.html',
  styleUrl: './movement-history.scss',
  host: { '(document:keydown.escape)': 'closeDetail()' },
})
export class MovementHistory {
  readonly #inventory = inject(InventoryService);
  readonly #toast = inject(ToastService);

  /** El padre lo incrementa tras registrar un movimiento: recarga listado y tarjetas. */
  readonly reloadKey = input(0);
  protected readonly filters = signal<readonly MovementFilterOption[]>(movementFilterOptions([]));
  protected readonly pageSize = MOVEMENT_HISTORY_PAGE_SIZE;
  protected readonly q = signal('');
  protected readonly typeKey = signal('');
  protected readonly from = signal('');
  protected readonly to = signal('');
  protected readonly page = signal(0);
  protected readonly rows = signal<readonly Movement[]>([]);
  protected readonly summary = signal<MovementSummary | null>(null);
  protected readonly totalElements = signal(0);
  protected readonly loading = signal(false);
  protected readonly formatDateTime = formatBusinessDateTime;
  protected readonly label = movementLabel;
  protected readonly note = movementNote;
  protected readonly originLabel = movementOriginLabel;
  protected readonly signed = signedQuantity;
  protected readonly tone = movementTone;
  protected readonly quantityTone = quantityTone;
  /** Movimiento abierto en el modal «Detalle del movimiento» (solo lectura). */
  protected readonly selected = signal<Movement | null>(null);
  #detailOrigin: HTMLElement | null = null;

  #requestId = 0;
  #summaryRequestId = 0;
  #firstReload = true;

  constructor() {
    void this.load();
    void this.loadOutputTypes();
    effect(() => {
      this.reloadKey();
      if (this.#firstReload) {
        this.#firstReload = false;
        return;
      }
      untracked(() => {
        void this.load();
        void this.loadOutputTypes();
      });
    });
  }

  /** Fecha 'DD/MM/YYYY' y hora 'HH:mm' (Bogotá) por separado, como la demo. */
  protected dateOf(value: string): string {
    return formatBusinessDateTime(value).split(' ')[0] ?? '';
  }

  protected timeOf(value: string): string {
    return formatBusinessDateTime(value).split(' ')[1] ?? '';
  }

  /** Referencia del pedido asociado cuando la etiqueta de origen no la incluye ya. */
  protected extraOrderRef(move: Movement): string | null {
    if (move.orderId === null || move.orderId === undefined) return null;
    const reference = `Pedido #${move.orderId}`;
    return movementOriginLabel(move) === reference ? null : reference;
  }

  protected openDetail(move: Movement, event: Event): void {
    this.#detailOrigin = event.currentTarget instanceof HTMLElement ? event.currentTarget : null;
    this.selected.set(move);
  }

  /** Enter o Espacio sobre la fila (no sobre un control interno) abre el detalle. */
  protected onRowKey(move: Movement, event: Event): void {
    if (event.target !== event.currentTarget) return;
    event.preventDefault();
    this.openDetail(move, event);
  }

  /** Cierra el detalle y devuelve el foco a la fila que lo abrió. */
  protected closeDetail(): void {
    if (this.selected() === null) return;
    this.selected.set(null);
    this.#detailOrigin?.focus();
    this.#detailOrigin = null;
  }

  protected onSearch(value: string): void {
    this.q.set(value);
    this.#goToFirstPage();
  }

  protected onType(key: string): void {
    this.typeKey.set(key);
    this.#goToFirstPage();
  }

  protected onFrom(value: string): void {
    this.from.set(value);
    this.#goToFirstPage();
  }

  protected onTo(value: string): void {
    this.to.set(value);
    this.#goToFirstPage();
  }

  protected onPage(page: number): void {
    this.page.set(page);
    void this.loadRows();
  }

  #selected(): MovementFilterOption | undefined {
    return this.filters().find((option) => option.key === this.typeKey());
  }

  #goToFirstPage(): void {
    this.page.set(0);
    void this.load();
  }

  /** Tipos de salida configurables (incluidos los inactivos, que aparecen en movimientos históricos). */
  async loadOutputTypes(): Promise<void> {
    try {
      this.filters.set(movementFilterOptions(await this.#inventory.outputTypes()));
    } catch {
      // Sin tipos configurables el filtro conserva las opciones fijas.
    }
  }

  /**
   * Rango incoherente (desde posterior a hasta). Las fechas ISO (YYYY-MM-DD) se comparan como texto.
   * Mientras lo sea no se llama al backend: el listado y las tarjetas conservan el último valor válido
   * (así no aparece un «—» engañoso; «—» solo sale si la carga ya había fallado).
   */
  protected readonly invalidRange = computed(() => {
    const from = this.from();
    const to = this.to();
    return from !== '' && to !== '' && from > to;
  });

  /** Recarga el listado y las tarjetas con los mismos filtros activos. */
  async load(): Promise<void> {
    if (this.invalidRange()) return;
    await Promise.all([this.loadRows(), this.loadSummary()]);
  }

  #activeFilters() {
    const option = this.#selected();
    return { q: this.q(), type: option?.type ?? null, outputTypeId: option?.outputTypeId ?? null, from: this.from(), to: this.to() };
  }

  async loadSummary(): Promise<void> {
    if (this.invalidRange()) return;
    const requestId = ++this.#summaryRequestId;
    try {
      const result = await this.#inventory.movementSummary(this.#activeFilters());
      if (requestId === this.#summaryRequestId) this.summary.set(result);
    } catch {
      if (requestId === this.#summaryRequestId) this.summary.set(null);
    }
  }

  async loadRows(): Promise<void> {
    if (this.invalidRange()) return;
    const requestId = ++this.#requestId;
    this.loading.set(true);
    try {
      const result = await this.#inventory.listMovements({
        ...this.#activeFilters(),
        page: this.page(),
        size: this.pageSize,
      });
      if (requestId === this.#requestId) {
        this.rows.set(result.content);
        this.totalElements.set(result.totalElements);
      }
    } catch (error) {
      if (requestId === this.#requestId) this.#toast.error(problemMessage(error));
    } finally {
      if (requestId === this.#requestId) this.loading.set(false);
    }
  }
}
