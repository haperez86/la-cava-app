import { CdkTrapFocus } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import {
  FieldTree,
  FormField,
  ValidationError,
  form,
  maxLength,
  submit,
  validate,
} from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { Bill, OpenAccount, accountLabel, PayRequest, PaymentMethod } from './billing.model';
import { CHARGE_METHODS, paymentMethodLabel, requiresReference } from './payment-method';
import { IdempotencyKeys } from '../orders/idempotency-key';
import { BillingService } from './billing.service';

export const RECEIVED_REQUIRED = 'Indica el valor recibido.';
export const RECEIVED_DECIMALS = 'El valor admite máximo 2 decimales.';
export const RECEIVED_BELOW_TOTAL = 'El valor recibido es menor que el total.';
export const APPROVAL_REQUIRED = 'Indica el número de aprobación del datáfono.';
/** HU-32 CA1 (D55): la referencia bancaria es obligatoria al cobrar por transferencia (máximo 40, como el backend). */
export const TRANSFER_REFERENCE_REQUIRED = 'Indica la referencia de la transferencia.';
/** S1: Nequi y Daviplata exigen la referencia del pago, igual que la transferencia. */
export function referenceRequiredMessage(method: PaymentMethod): string {
  return method === 'TRANSFER'
    ? TRANSFER_REFERENCE_REQUIRED
    : `Indica la referencia del pago de ${paymentMethodLabel(method)}.`;
}
export const TRANSFER_REFERENCE_MAX_LENGTH = 40;
/** HU-33 CA5: aprobación del datáfono hasta 40 caracteres y documento/NIT hasta 20 (igual que el backend). */
export const APPROVAL_MAX_LENGTH = 40;
export const DOC_MAX_LENGTH = 20;
export const EMAIL_INVALID = 'El correo no es válido.';

const EMAIL_PATTERN = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

interface PayModel {
  method: PaymentMethod;
  received: number;
  approvalCode: string;
  transferReference: string;
  customerName: string;
  customerDoc: string;
  customerEmail: string;
}

/** Vueltas de un pago en efectivo: nunca negativas y sin errores de coma flotante. */
export function changeOf(received: number, total: number): number {
  return Number.isFinite(received) ? Math.max(0, Math.round((received - total) * 100) / 100) : 0;
}

/**
 * Modal "Cobrar cuenta · Mesa N / Nombre · Ticket N" (LCV-HU-17 CA3, D46): medio de pago, valor recibido con vueltas, aprobación del datáfono y
 * datos opcionales del cliente. Las reglas se validan antes de enviar y el backend las vuelve a validar (422 por
 * campo); un 409 (sin turno o mesa ya cobrada) avisa al padre para que recargue.
 */
@Component({
  selector: 'app-pay-dialog',
  imports: [FormField, CdkTrapFocus, CopCurrencyPipe],
  templateUrl: './pay-dialog.html',
  styleUrl: './pay-dialog.scss',
  host: { '(document:keydown.escape)': 'onClose()' },
})
export class PayDialog implements OnInit {
  readonly #keys = new IdempotencyKeys();
  readonly #service = inject(BillingService);
  readonly #toast = inject(ToastService);

  readonly account = input.required<OpenAccount>();
  protected readonly label = computed(() => accountLabel(this.account()));
  readonly paid = output<Bill>();
  /** El cobro no procede (409): el padre cierra el modal y recarga las cuentas. */
  readonly stale = output<void>();
  readonly closed = output<void>();

  protected readonly methodLabel = paymentMethodLabel;
  protected readonly methods = CHARGE_METHODS;
  protected readonly submitting = signal(false);
  protected readonly model = signal<PayModel>({
    method: 'CASH',
    received: 0,
    approvalCode: '',
    transferReference: '',
    customerName: '',
    customerDoc: '',
    customerEmail: '',
  });
  protected readonly payForm = form(this.model, (p) => {
    // Un input numérico vacío deja NaN en el modelo.
    validate(p.received, ({ value, valueOf }) => {
      if (valueOf(p.method) !== 'CASH') {
        return undefined;
      }
      const received = value();
      if (!Number.isFinite(received)) {
        return { kind: 'received', message: RECEIVED_REQUIRED };
      }
      if (Math.round(received * 100) / 100 !== received) {
        return { kind: 'received', message: RECEIVED_DECIMALS };
      }
      return received < this.account().total
        ? { kind: 'received', message: RECEIVED_BELOW_TOTAL }
        : undefined;
    });
    validate(p.approvalCode, ({ value, valueOf }) =>
      valueOf(p.method) === 'CARD' && !value().trim()
        ? { kind: 'approval', message: APPROVAL_REQUIRED }
        : undefined,
    );
    validate(p.transferReference, ({ value, valueOf }) =>
      requiresReference(valueOf(p.method)) && !value().trim()
        ? { kind: 'transferReference', message: referenceRequiredMessage(valueOf(p.method)) }
        : undefined,
    );
    maxLength(p.transferReference, TRANSFER_REFERENCE_MAX_LENGTH, {
      message: `Máximo ${TRANSFER_REFERENCE_MAX_LENGTH} caracteres.`,
    });
    maxLength(p.approvalCode, APPROVAL_MAX_LENGTH, { message: `Máximo ${APPROVAL_MAX_LENGTH} caracteres.` });
    maxLength(p.customerName, 80, { message: 'Máximo 80 caracteres.' });
    maxLength(p.customerDoc, DOC_MAX_LENGTH, { message: `Máximo ${DOC_MAX_LENGTH} caracteres.` });
    validate(p.customerEmail, ({ value }) => {
      const email = value().trim();
      return email && !EMAIL_PATTERN.test(email) ? { kind: 'email', message: EMAIL_INVALID } : undefined;
    });
  });

  protected readonly isCash = computed(() => this.model().method === 'CASH');
  protected readonly isCard = computed(() => this.model().method === 'CARD');
  /** Transferencia, Nequi o Daviplata: piden la referencia del pago. */
  protected readonly needsReference = computed(() => requiresReference(this.model().method));
  protected readonly referenceLabel = computed(() => {
    const method = this.model().method;
    return method === 'TRANSFER' ? 'Referencia de la transferencia *' : `Referencia del pago de ${paymentMethodLabel(method)} *`;
  });
  protected readonly change = computed(() => changeOf(this.model().received, this.account().total));

  ngOnInit(): void {
    // Como en la demo: el valor recibido arranca en el total.
    this.model.update((m) => ({ ...m, received: this.account().total }));
  }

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
    await submit(this.payForm, async () => {
      this.submitting.set(true);
      try {
        const request = this.#request();
        const bill = await this.#service.pay(this.account().tableId, request, this.#keys.keyFor(request));
        this.#keys.reset();
        this.paid.emit(bill);
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  #request(): PayRequest {
    const m = this.model();
    const name = m.customerName.trim();
    const doc = m.customerDoc.trim();
    const email = m.customerEmail.trim();
    return {
      paymentMethod: m.method,
      ...(m.method === 'CASH' ? { receivedAmount: m.received } : {}),
      ...(m.method === 'CARD' ? { approvalCode: m.approvalCode.trim() } : {}),
      ...(requiresReference(m.method) ? { transferReference: m.transferReference.trim() } : {}),
      ...(name ? { customerName: name } : {}),
      ...(doc ? { customerDoc: doc } : {}),
      ...(email ? { customerEmail: email } : {}),
    };
  }

  /** 422/400 por campo → error del campo; 409 → toast y recarga del padre; lo demás → toast. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    if (status === 409) {
      this.#toast.error(problemMessage(error, 'La cuenta ya no se puede cobrar.'));
      this.stale.emit();
      return undefined;
    }
    const targets: Record<string, FieldTree<unknown>> = {
      receivedAmount: this.payForm.received,
      approvalCode: this.payForm.approvalCode,
      transferReference: this.payForm.transferReference,
      customerName: this.payForm.customerName,
      customerDoc: this.payForm.customerDoc,
      customerEmail: this.payForm.customerEmail,
    };
    const errors = status === 422 || status === 400 ? (problemOf(error)?.errors ?? []) : [];
    const mapped: ValidationError.WithOptionalFieldTree[] = [];
    for (const { field, message } of errors) {
      if (targets[field]) {
        mapped.push({ kind: 'server', message, fieldTree: targets[field] });
      }
    }
    if (mapped.length) {
      return mapped;
    }
    this.#toast.error(problemMessage(error, 'No se pudo cobrar la cuenta.'));
    return undefined;
  }
}
