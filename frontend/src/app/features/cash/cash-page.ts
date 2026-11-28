import { Component, computed, inject, signal } from '@angular/core';
import { FormField, form, min, submit, validate } from '@angular/forms/signals';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { ToastService } from '../../core/notifications/toast.service';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { CopCurrencyPipe, formatCop } from '../../shared/pipes/cop-currency.pipe';
import { IssuedBills } from '../billing/issued-bills';
import { OpenAccounts } from '../billing/open-accounts';
import { ConfirmDialog } from '../inventory/confirm-dialog';
import { CashCount, blockNegativeKeys } from './cash-count';
import { CashMovementForm } from './cash-movement-form';
import { CASH_RESULT_LABELS, CashMovement, CashSession, resultOf } from './cash.model';
import { CashService } from './cash.service';

export const OPENING_INVALID = 'La base inicial debe ser mayor que cero.';
export const NO_OPEN_SHIFT = 'No hay un turno de caja abierto.';

/** Mensaje de la confirmación de cierre: esperado, contado, diferencia y resultado del conteo guardado. */
export function closeMessage(session: CashSession): string {
  const result = session.result ? CASH_RESULT_LABELS[session.result] : '';
  return (
    `Efectivo esperado: ${formatCop(session.expectedCash)}. ` +
    `Efectivo contado: ${formatCop(session.countedCash)}. ` +
    `Diferencia: ${formatCop(session.difference)} (${result}).`
  );
}

/**
 * Caja `/caja` (D44, D52): para el Administrador, apertura del turno con su base, movimientos con concepto, resumen con el
 * efectivo esperado, conteo por denominación y cierre. Con HU-17 suma las cuentas por cobrar (D46). El Cajero
 * (HU-30) solo ve cuentas por cobrar y facturas de hoy.
 */
@Component({
  selector: 'app-cash-page',
  imports: [FormField, CashMovementForm, CashCount, ConfirmDialog, CopCurrencyPipe, OpenAccounts, IssuedBills],
  templateUrl: './cash-page.html',
  styleUrl: './cash-page.scss',
})
export class CashPage {
  readonly #service = inject(CashService);
  readonly #toast = inject(ToastService);
  readonly #auth = inject(AuthService);

  /** D52: solo el Administrador abre, mueve, cuenta y cierra; el Cajero solo cobra y reimprime. */
  protected readonly isAdmin = computed(() => this.#auth.role() === 'ADMIN');
  protected readonly resultLabels = CASH_RESULT_LABELS;
  protected readonly blockKeys = blockNegativeKeys;
  protected readonly formatTime = formatBusinessDateTime;
  protected readonly session = signal<CashSession | null>(null);
  /** Último turno cerrado en esta pantalla, para mostrar su resultado tras el cierre. */
  protected readonly lastClosed = signal<CashSession | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  protected readonly openingBusy = signal(false);
  protected readonly openingError = signal('');
  protected readonly movementOpen = signal(false);
  /** Turno con el conteo ya guardado que espera la confirmación del cierre. */
  protected readonly closing = signal<CashSession | null>(null);
  protected readonly closeBusy = signal(false);
  /** Sube tras un cobro para que "Facturas emitidas hoy" se recargue (HU-18). */
  protected readonly billsReload = signal(0);

  /** Total contado en vivo que reporta el conteo; alimenta el resumen del arqueo de arriba (CA3). */
  protected readonly liveCounted = signal(0);
  protected readonly liveDifference = computed(
    () => this.liveCounted() - (this.session()?.expectedCash ?? 0),
  );
  protected readonly liveResult = computed(() => resultOf(this.liveDifference()));

  protected readonly openingModel = signal({ openingAmount: 0 });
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
    return this.session() ? 'Abierto' : 'Sin apertura';
  });
  protected readonly closeText = computed(() => {
    const session = this.closing();
    return session ? closeMessage(session) : '';
  });

  constructor() {
    void this.load();
    // D46: un cobro (propio o de otro usuario) cambia el efectivo esperado del turno.
    refreshOnOrderChange(() => void this.load(true));
    refreshOnReconnect(() => void this.load(true));
  }

  /** CA1 de HU-17: lleva al formulario de apertura desde el aviso de "caja cerrada". */
  protected focusOpening(): void {
    document.getElementById('cash-opening')?.focus();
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

  protected async openShift(): Promise<void> {
    this.openingError.set('');
    await submit(this.openingForm, async () => {
      this.openingBusy.set(true);
      try {
        const session = await this.#service.open(this.openingModel().openingAmount);
        this.session.set(session);
        this.lastClosed.set(null);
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

  protected async confirmClose(): Promise<void> {
    this.closeBusy.set(true);
    try {
      const closed = await this.#service.close();
      this.closing.set(null);
      this.session.set(null);
      this.lastClosed.set(closed);
      this.#toast.success('Cierre de caja registrado.');
    } catch (e) {
      this.closing.set(null);
      this.#toast.error(problemMessage(e, 'No se pudo cerrar la caja.'));
      void this.load();
    } finally {
      this.closeBusy.set(false);
    }
  }
}
