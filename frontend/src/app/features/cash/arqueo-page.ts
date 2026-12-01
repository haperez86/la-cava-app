import { Component, computed, inject, signal } from '@angular/core';
import { FormField, form, min, submit, validate } from '@angular/forms/signals';
import { Router } from '@angular/router';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { ToastService } from '../../core/notifications/toast.service';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { CopCurrencyPipe, formatCop } from '../../shared/pipes/cop-currency.pipe';
import { CashCount, blockNegativeKeys } from './cash-count';
import { CashMovementForm } from './cash-movement-form';
import { CloseDialog, closeMessage } from './close-dialog';
import { ReconciliationBills } from './reconciliation-bills';
import {
  CASH_RESULT_LABELS,
  CashMovement,
  CashResult,
  CashSession,
  COUNT_STALE_CODE,
  OPEN_ACCOUNTS_CODE,
  OpenAccountsSummary,
  ReconciliationKey,
  RECONCILIATION_STATUS_LABELS,
  isLegacyKey,
  methodOfKey,
  problemCode,
  reconciliationKey,
  reconciliationLabel,
  resultOf,
} from './cash.model';
import { CashService } from './cash.service';

export const OPENING_INVALID = 'La base inicial debe ser mayor que cero.';
export const NO_OPEN_SHIFT = 'No hay un turno de caja abierto.';

export { closeMessage };

/**
 * Arqueo de caja `/arqueo` (HU-33, D52, D56; solo el Administrador): un solo bloque de tarjetas arriba (estado, base,
 * efectivo esperado, total contado, diferencia y resultado), apertura del turno con su base, movimientos, resumen,
 * conteo por denominación y cierre. Tras cerrar se ve "Cerrado" con su resultado y "Abrir nuevo turno".
 */
@Component({
  selector: 'app-arqueo-page',
  imports: [FormField, CashMovementForm, CashCount, CloseDialog, ReconciliationBills, CopCurrencyPipe],
  templateUrl: './arqueo-page.html',
  styleUrl: './arqueo-page.scss',
})
export class ArqueoPage {
  readonly #service = inject(CashService);
  readonly #toast = inject(ToastService);
  readonly #router = inject(Router);

  protected readonly resultLabels = CASH_RESULT_LABELS;
  protected readonly blockKeys = blockNegativeKeys;
  protected readonly formatTime = formatBusinessDateTime;
  protected readonly session = signal<CashSession | null>(null);
  /** Último turno cerrado en esta pantalla: el backend no devuelve turnos cerrados (CA4). */
  protected readonly lastClosed = signal<CashSession | null>(null);
  /** "Abrir nuevo turno": muestra el formulario de apertura tras un cierre. */
  protected readonly reopening = signal(false);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  protected readonly openingBusy = signal(false);
  protected readonly openingError = signal('');
  protected readonly movementOpen = signal(false);
  /** Turno con el conteo ya guardado que espera la confirmación del cierre. */
  protected readonly closing = signal<CashSession | null>(null);
  protected readonly closeBusy = signal(false);
  protected readonly statusLabels = RECONCILIATION_STATUS_LABELS;
  /** Medio del turno cerrado cuyo listado de facturas está abierto (CA4 de HU-32). */
  protected readonly viewingBills = signal<ReconciliationKey | null>(null);
  protected readonly keyOf = reconciliationKey;
  protected readonly labelOfRow = reconciliationLabel;
  protected readonly methodOf = methodOfKey;
  protected readonly legacyOf = isLegacyKey;

  /** Total contado en vivo que reporta el conteo; alimenta las tarjetas de arriba. */
  protected readonly liveCounted = signal(0);

  /** Tarjetas: del turno abierto (conteo en vivo) o, tras cerrar, del turno cerrado. */
  protected readonly shown = computed(() => this.session() ?? this.lastClosed());
  protected readonly cardCounted = computed(() =>
    this.session() ? this.liveCounted() : (this.lastClosed()?.countedCash ?? 0),
  );
  /** HU-40 CA5: turno abierto sin conteo guardado ni cantidades escritas: el resultado está pendiente, no es un faltante. */
  protected readonly cardPending = computed(
    () => this.session() !== null && this.session()?.countedCash == null && this.liveCounted() === 0,
  );
  protected readonly cardDifference = computed(() =>
    this.session()
      ? this.liveCounted() - (this.session()?.expectedCash ?? 0)
      : (this.lastClosed()?.difference ?? 0),
  );
  protected readonly cardResult = computed<CashResult>(() =>
    this.session()
      ? resultOf(this.cardDifference())
      : (this.lastClosed()?.result ?? resultOf(this.cardDifference())),
  );

  protected readonly openingModel = signal<{ openingAmount: number }>({ openingAmount: Number.NaN });
  protected readonly openingForm = form(this.openingModel, (p) => {
    min(p.openingAmount, 1, { message: OPENING_INVALID });
    // Un input numérico vacío deja NaN en el modelo.
    validate(p.openingAmount, ({ value }) =>
      Number.isInteger(value()) && value() > 0 ? undefined : { kind: 'opening', message: OPENING_INVALID },
    );
  });

  protected readonly statusLabel = computed(() => {
    if (this.loading()) {
      return 'Cargando…';
    }
    if (this.session()) {
      return 'Abierto';
    }
    return this.lastClosed() ? 'Cerrado' : 'Sin apertura';
  });
  /** El formulario de apertura se ve sin turno, salvo recién cerrado hasta pulsar "Abrir nuevo turno". */
  protected readonly showOpeningForm = computed(() => !this.lastClosed() || this.reopening());

  constructor() {
    void this.load();
    // D46: un cobro (propio o de otro usuario) cambia el efectivo esperado del turno.
    refreshOnOrderChange(() => void this.load(true));
    refreshOnReconnect(() => void this.load(true));
  }

  /** `silent`: refresco en segundo plano (SSE) sin el estado "Cargando…". */
  protected async load(silent = false): Promise<void> {
    if (!silent) {
      this.loading.set(true);
    }
    this.loadError.set('');
    try {
      this.session.set(await this.#service.current());
    } catch (e) {
      this.loadError.set(problemMessage(e, 'No se pudo cargar la caja.'));
    } finally {
      this.loading.set(false);
    }
  }

  protected goToHistory(): void {
    void this.#router.navigateByUrl('/arqueo/historial');
  }

  protected toggleBills(key: ReconciliationKey): void {
    this.viewingBills.update((current) => (current === key ? null : key));
  }

  protected labelOf(session: CashSession, key: ReconciliationKey): string {
    const row = session.reconciliations.find((r) => reconciliationKey(r) === key);
    return row ? reconciliationLabel(row) : '';
  }

  protected startNewShift(): void {
    this.viewingBills.set(null);
    this.reopening.set(true);
    setTimeout(() => document.getElementById('cash-opening')?.focus());
  }

  protected async openShift(): Promise<void> {
    this.openingError.set('');
    await submit(this.openingForm, async () => {
      this.openingBusy.set(true);
      try {
        const session = await this.#service.open(this.openingModel().openingAmount);
        this.session.set(session);
        this.lastClosed.set(null);
        this.reopening.set(false);
        this.liveCounted.set(0);
        this.#toast.success(`Caja abierta con base ${formatCop(session.openingAmount)}.`);
      } catch (e) {
        this.openingError.set(problemMessage(e, 'No se pudo abrir la caja.'));
        // 409: otro usuario ya abrió el turno; se muestra el vigente.
        void this.load();
      } finally {
        this.openingBusy.set(false);
      }
    });
  }

  protected onMovementSaved(movement: CashMovement): void {
    this.movementOpen.set(false);
    this.#toast.success(
      `${movement.type === 'IN' ? 'Entrada' : 'Salida'} registrada: ${formatCop(movement.amount)}.`,
    );
    void this.load();
  }

  protected async confirmClose(confirmOpenAccounts: OpenAccountsSummary | null): Promise<void> {
    this.closeBusy.set(true);
    try {
      const closed = await this.#service.close(confirmOpenAccounts);
      this.closing.set(null);
      this.session.set(null);
      this.lastClosed.set(closed);
      this.reopening.set(false);
      const open = closed.closedWithOpenAccounts;
      this.#toast.success(
        open
          ? `Cierre de caja registrado. Quedaron ${open.count} cuentas abiertas sin cobrar (${formatCop(open.total)}).`
          : 'Cierre de caja registrado.',
      );
    } catch (e) {
      this.closing.set(null);
      const code = problemCode(e);
      if (code === COUNT_STALE_CODE) {
        this.#toast.error(
          'Hubo movimientos después del conteo. Revisa el arqueo y vuelve a guardar el conteo antes de cerrar.',
        );
      } else if (code === OPEN_ACCOUNTS_CODE) {
        this.#toast.error('Las cuentas abiertas cambiaron. Revisa la advertencia y confirma de nuevo el cierre.');
      } else {
        this.#toast.error(problemMessage(e, 'No se pudo cerrar la caja.'));
      }
      void this.load();
    } finally {
      this.closeBusy.set(false);
    }
  }
}
