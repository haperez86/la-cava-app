import { Component, computed, effect, inject, input, linkedSignal, output, signal } from '@angular/core';
import { FormField, applyEach, form, min, submit, validate } from '@angular/forms/signals';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { ConfirmDialog } from '../inventory/confirm-dialog';
import { CashSession, DENOMINATIONS } from './cash.model';
import { CashService } from './cash.service';

export const CLEAR_COUNT_MESSAGE =
  'Se pondrán en cero todas las cantidades del conteo. Para conservarlo, pulsa "Guardar conteo".';
export const COUNT_QUANTITY_INVALID = 'Ingresa una cantidad entera mayor o igual que cero.';

/** CA2: impide escribir signos o exponentes en un input numérico de enteros no negativos. */
export function blockNegativeKeys(event: KeyboardEvent): void {
  if (['-', '+', 'e', 'E', '.', ','].includes(event.key)) {
    event.preventDefault();
  }
}

interface CountLine {
  denomination: number;
  quantity: number;
}

interface CountModel {
  lines: CountLine[];
}

/**
 * Conteo de efectivo por denominación (LCV-HU-16 CA1): calcula contado, diferencia y resultado frente al esperado,
 * guarda el conteo y pide el cierre. Cerrar guarda primero el conteo para cerrar siempre con lo que se ve.
 */
@Component({
  selector: 'app-cash-count',
  imports: [FormField, CopCurrencyPipe, ConfirmDialog],
  templateUrl: './cash-count.html',
  styleUrl: './cash-count.scss',
})
export class CashCount {
  readonly #service = inject(CashService);
  readonly #toast = inject(ToastService);

  readonly session = input.required<CashSession>();
  /** Conteo guardado: el padre actualiza su turno. */
  readonly saved = output<CashSession>();
  /** Conteo guardado y listo para confirmar el cierre. */
  readonly closeRequested = output<CashSession>();
  /** Total contado en vivo: el resumen del arqueo vive arriba de la página (CA3). */
  readonly countedChange = output<number>();

  protected readonly blockKeys = blockNegativeKeys;
  protected readonly busy = signal(false);
  protected readonly clearMessage = CLEAR_COUNT_MESSAGE;
  /** "Limpiar conteo" pide confirmación antes de poner las cantidades en cero (HU-33 CA6, D56). */
  protected readonly clearAsked = signal(false);

  /** Cantidades guardadas por denominación; solo cambia cuando cambian de verdad (no al recargar el turno). */
  readonly #savedKey = computed(() =>
    JSON.stringify(this.session().counts.map((c) => [c.denomination, c.quantity])),
  );

  protected readonly model = linkedSignal<string, CountModel>({
    source: this.#savedKey,
    computation: () => ({
      lines: DENOMINATIONS.map((denomination) => ({
        denomination,
        quantity: this.session().counts.find((c) => c.denomination === denomination)?.quantity ?? 0,
      })),
    }),
  });

  protected readonly countForm = form(this.model, (p) => {
    applyEach(p.lines, (line) => {
      min(line.quantity, 0, { message: COUNT_QUANTITY_INVALID });
      // Un input numérico vacío deja NaN en el modelo: no es una cantidad válida.
      validate(line.quantity, ({ value }) =>
        Number.isInteger(value()) && value() >= 0
          ? undefined
          : { kind: 'quantity', message: COUNT_QUANTITY_INVALID },
      );
    });
  });

  protected readonly counted = computed(() =>
    this.model().lines.reduce(
      (sum, l) => sum + l.denomination * (Number.isInteger(l.quantity) && l.quantity > 0 ? l.quantity : 0),
      0,
    ),
  );

  constructor() {
    effect(() => this.countedChange.emit(this.counted()));
  }

  protected subtotal(line: CountLine): number {
    return line.denomination * (Number.isInteger(line.quantity) && line.quantity > 0 ? line.quantity : 0);
  }

  protected clear(): void {
    this.clearAsked.set(false);
    this.model.set({ lines: DENOMINATIONS.map((denomination) => ({ denomination, quantity: 0 })) });
  }

  protected onSave(): Promise<void> {
    return this.#persist((session) => {
      this.saved.emit(session);
      this.#toast.success('Conteo guardado.');
    });
  }

  protected onClose(): Promise<void> {
    return this.#persist((session) => {
      this.saved.emit(session);
      this.closeRequested.emit(session);
    });
  }

  async #persist(done: (session: CashSession) => void): Promise<void> {
    await submit(this.countForm, async () => {
      this.busy.set(true);
      try {
        done(await this.#service.saveCount(this.model().lines.map((l) => ({ ...l }))));
      } catch (e) {
        this.#toast.error(problemMessage(e, 'No se pudo guardar el conteo.'));
      } finally {
        this.busy.set(false);
      }
    });
  }
}
