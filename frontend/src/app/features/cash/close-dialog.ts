import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, computed, input, output } from '@angular/core';
import { CopCurrencyPipe, formatCop } from '../../shared/pipes/cop-currency.pipe';
import { CASH_RESULT_LABELS, CashSession, RECONCILIATION_STATUS_LABELS } from './cash.model';

export const CLOSE_BLOCKED_PREFIX = 'Falta el total reportado de ';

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
 * Confirmación de cierre de turno (HU-32, D55): el efectivo (esperado, contado, diferencia y resultado) y, por medio, el
 * esperado de las facturas del turno, lo reportado, la diferencia y su estado; una diferencia queda "Por revisar" y no
 * bloquea. Si un medio con facturas sigue pendiente de reportar, el cierre se bloquea (el backend responde 409).
 */
@Component({
  selector: 'app-close-dialog',
  imports: [CdkTrapFocus, CopCurrencyPipe],
  templateUrl: './close-dialog.html',
  styleUrl: './close-dialog.scss',
  host: { '(document:keydown.escape)': 'onCancel()' },
})
export class CloseDialog {
  readonly session = input.required<CashSession>();
  readonly busy = input(false);

  readonly confirmed = output<void>();
  readonly cancelled = output<void>();

  protected readonly statusLabels = RECONCILIATION_STATUS_LABELS;
  protected readonly message = computed(() => closeMessage(this.session()));
  /** Medios con facturas en el turno y sin reportado: bloquean el cierre (CA3). */
  protected readonly missing = computed(() =>
    this.session().reconciliations.filter((r) => r.result === 'PENDING'),
  );
  protected readonly blockedText = computed(
    () =>
      `${CLOSE_BLOCKED_PREFIX}${this.missing()
        .map((r) => r.label.toLowerCase())
        .join(' y ')}. Digítalo y guarda el conteo para poder cerrar.`,
  );

  protected onCancel(): void {
    if (!this.busy()) {
      this.cancelled.emit();
    }
  }
}
