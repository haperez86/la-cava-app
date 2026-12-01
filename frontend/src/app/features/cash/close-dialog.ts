import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, computed, input, output, signal } from '@angular/core';
import { CopCurrencyPipe, formatCop } from '../../shared/pipes/cop-currency.pipe';
import {
  CASH_RESULT_LABELS,
  CashSession,
  OpenAccountsSummary,
  RECONCILIATION_STATUS_LABELS,
  reconciliationKey,
  reconciliationLabel,
} from './cash.model';

export const CLOSE_BLOCKED_PREFIX = 'Falta el total reportado de ';

/** «a», «a y b» o «a, b y c». */
export function joinLabels(labels: readonly string[]): string {
  return labels.length <= 1 ? (labels[0] ?? '') : `${labels.slice(0, -1).join(', ')} y ${labels[labels.length - 1]}`;
}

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
 * Confirmación de cierre de turno (HU-32, D55): el efectivo (esperado, contado, diferencia y resultado) y, por balde, el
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

  /** Emite la confirmación de las cuentas abiertas que se advirtieron (null si no había). */
  readonly confirmed = output<OpenAccountsSummary | null>();
  readonly cancelled = output<void>();

  protected readonly statusLabels = RECONCILIATION_STATUS_LABELS;
  /** S16: cuentas abiertas sin cobrar al momento de cerrar; el cierre las deja abiertas. */
  protected readonly pending = computed(() => {
    const open = this.session().openAccounts;
    return open && open.count > 0 ? open : null;
  });
  protected readonly acknowledged = signal(false);
  protected readonly canConfirm = computed(
    () => this.missing().length === 0 && (this.pending() === null || this.acknowledged()),
  );
  protected readonly keyOf = reconciliationKey;
  protected readonly labelOf = reconciliationLabel;
  protected readonly message = computed(() => closeMessage(this.session()));
  /** Medios con facturas en el turno y sin reportado: bloquean el cierre (CA3). */
  protected readonly missing = computed(() =>
    this.session().reconciliations.filter((r) => r.result === 'PENDING'),
  );
  protected readonly blockedText = computed(
    () =>
      `${CLOSE_BLOCKED_PREFIX}${joinLabels(this.missing().map((r) => reconciliationLabel(r).toLowerCase()))}. ` +
      'Digítalo y guarda el conteo para poder cerrar.',
  );

  protected onConfirm(): void {
    if (this.canConfirm()) {
      this.confirmed.emit(this.pending());
    }
  }

  protected onCancel(): void {
    if (!this.busy()) {
      this.cancelled.emit();
    }
  }
}
