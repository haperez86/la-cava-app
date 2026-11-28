import { CdkTrapFocus } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, output, signal } from '@angular/core';
import {
  FieldTree,
  FormField,
  ValidationError,
  form,
  maxLength,
  min,
  submit,
  validate,
} from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { CopCurrencyPipe, formatCop } from '../../shared/pipes/cop-currency.pipe';
import { blockNegativeKeys } from './cash-count';
import { CashMovement, CashMovementType } from './cash.model';
import { CashService } from './cash.service';

export const MOVEMENT_AMOUNT_POSITIVE = 'Ingresa un valor entero mayor que cero.';
export const MOVEMENT_REASON_REQUIRED = 'Indica el concepto del movimiento.';
export const MOVEMENT_REASON_MAX_LENGTH = 120;

interface CashMovementModel {
  type: CashMovementType;
  amount: number;
  reason: string;
}

/** Modal "Movimiento de caja" (LCV-HU-16 CA1): entrada o salida con valor > 0 y concepto obligatorio. */
@Component({
  selector: 'app-cash-movement-form',
  imports: [FormField, CdkTrapFocus, CopCurrencyPipe],
  templateUrl: './cash-movement-form.html',
  styleUrl: './cash-movement-form.scss',
  host: { '(document:keydown.escape)': 'onClose()' },
})
export class CashMovementForm {
  readonly #service = inject(CashService);
  readonly #toast = inject(ToastService);

  /** Efectivo esperado del turno, para avisar antes de enviar una salida mayor. */
  readonly expected = input(0);
  readonly saved = output<CashMovement>();
  readonly closed = output<void>();

  protected readonly blockKeys = blockNegativeKeys;
  protected readonly submitting = signal(false);
  protected readonly model = signal<CashMovementModel>({ type: 'IN', amount: 0, reason: '' });
  protected readonly movementForm = form(this.model, (p) => {
    min(p.amount, 1, { message: MOVEMENT_AMOUNT_POSITIVE });
    // Un input numérico vacío deja NaN en el modelo: cuenta como "sin valor".
    validate(p.amount, ({ value }) =>
      Number.isInteger(value()) && value() > 0
        ? undefined
        : { kind: 'amount', message: MOVEMENT_AMOUNT_POSITIVE },
    );
    validate(p.amount, ({ value, valueOf }) =>
      valueOf(p.type) === 'OUT' && value() > this.expected()
        ? {
            kind: 'expected',
            message: `La salida supera el efectivo esperado (${formatCop(this.expected())}).`,
          }
        : undefined,
    );
    validate(p.reason, ({ value }) =>
      value().trim() ? undefined : { kind: 'reason', message: MOVEMENT_REASON_REQUIRED },
    );
    maxLength(p.reason, MOVEMENT_REASON_MAX_LENGTH, {
      message: `Máximo ${MOVEMENT_REASON_MAX_LENGTH} caracteres.`,
    });
  });

  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected onClose(): void {
    if (!this.submitting()) {
      this.closed.emit();
    }
  }

  protected async onSubmit(): Promise<void> {
    await submit(this.movementForm, async () => {
      this.submitting.set(true);
      try {
        const m = this.model();
        this.saved.emit(
          await this.#service.addMovement({ type: m.type, amount: m.amount, reason: m.reason.trim() }),
        );
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  /** 400 por campo → error del campo; lo demás (409 sin turno, 422, red) → toast. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    const errors = status === 400 ? (problemOf(error)?.errors ?? []) : [];
    const targets: Record<string, FieldTree<unknown>> = {
      type: this.movementForm.type,
      amount: this.movementForm.amount,
      reason: this.movementForm.reason,
    };
    const mapped: ValidationError.WithOptionalFieldTree[] = [];
    for (const { field, message } of errors) {
      if (targets[field]) {
        mapped.push({ kind: 'server', message, fieldTree: targets[field] });
      }
    }
    if (mapped.length) {
      return mapped;
    }
    this.#toast.error(problemMessage(error, 'No se pudo registrar el movimiento de caja.'));
    return undefined;
  }
}
