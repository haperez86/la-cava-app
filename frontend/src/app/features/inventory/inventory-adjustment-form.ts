import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, output, signal } from '@angular/core';
import {
  FieldTree,
  FormField,
  ValidationError,
  form,
  maxLength,
  required,
  submit,
  validate,
} from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { businessToday } from '../../shared/dates/business-date';
import { AdjustmentRequest, StockProductOption } from './inventory.model';
import { InventoryService } from './inventory.service';
import { NOTE_MAX_LENGTH } from './lot-out-form';

export const COUNTED_STOCK_INTEGER = 'La existencia contada debe ser un número entero.';
export const COUNTED_STOCK_NONNEGATIVE = 'La existencia contada no puede ser negativa.';
export const ADJUSTMENT_REASON_REQUIRED = 'Escribe el motivo del ajuste.';
export const ADJUSTMENT_EXPIRY_REQUIRED = 'Indica la fecha de vencimiento del sobrante.';

interface AdjustmentFormModel {
  productId: string;
  countedStock: number;
  reason: string;
  expiresOn: string;
}

@Component({
  selector: 'app-inventory-adjustment-form',
  imports: [FormField],
  templateUrl: './inventory-adjustment-form.html',
  styleUrl: './inventory-adjustment-form.scss',
})
export class InventoryAdjustmentForm {
  readonly #inventory = inject(InventoryService);
  readonly #toast = inject(ToastService);

  readonly saved = output<void>();
  readonly cancelled = output<void>();
  protected readonly products = signal<readonly StockProductOption[]>([]);
  protected readonly loadingProducts = signal(true);
  protected readonly submitting = signal(false);
  protected readonly model = signal<AdjustmentFormModel>({ productId: '', countedStock: 0, reason: '', expiresOn: '' });
  protected readonly selected = computed(() => this.products().find((p) => String(p.id) === this.model().productId));
  protected readonly positiveDelta = computed(() => {
    const product = this.selected();
    return !!product && this.model().countedStock > product.available;
  });
  protected readonly form = form(this.model, (p) => {
    required(p.productId, { message: 'Elige un producto.' });
    validate(p.countedStock, ({ value }) => {
      const count = value();
      if (!Number.isFinite(count) || count < 0) return { kind: 'nonnegative', message: COUNTED_STOCK_NONNEGATIVE };
      return Number.isInteger(count) ? null : { kind: 'integer', message: COUNTED_STOCK_INTEGER };
    });
    validate(p.reason, ({ value }) => value().trim() ? null : { kind: 'required', message: ADJUSTMENT_REASON_REQUIRED });
    maxLength(p.reason, NOTE_MAX_LENGTH, { message: `Máximo ${NOTE_MAX_LENGTH} caracteres.` });
    required(p.expiresOn, {
      message: ADJUSTMENT_EXPIRY_REQUIRED,
      when: () => this.positiveDelta(),
    });
    validate(p.expiresOn, ({ value }) =>
      this.positiveDelta() && value() !== '' && value() < businessToday()
        ? { kind: 'past', message: 'El vencimiento no puede ser anterior a hoy.' }
        : null,
    );
  });

  /** Producto que llega preseleccionado desde la acción "Movimiento" de una fila. */
  readonly productId = input<number | null>(null);

  constructor() {
    void this.#loadProducts();
  }

  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected onProductChange(productId: string): void {
    this.model.update((current) => ({ ...current, productId, expiresOn: '' }));
  }

  protected async onSubmit(): Promise<void> {
    await submit(this.form, async () => {
      this.submitting.set(true);
      try {
        await this.#inventory.adjust(this.#body());
        this.saved.emit();
        return undefined;
      } catch (error) {
        return this.#serverErrors(error);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  async #loadProducts(): Promise<void> {
    try {
      this.products.set(await this.#inventory.productOptions());
      const preselected = this.productId();
      if (preselected !== null && this.products().some((p) => p.id === preselected)) {
        this.onProductChange(String(preselected));
      }
    } catch (error) {
      this.#toast.error(problemMessage(error));
    } finally {
      this.loadingProducts.set(false);
    }
  }

  #body(): AdjustmentRequest {
    const model = this.model();
    return {
      productId: Number(model.productId),
      countedStock: model.countedStock,
      reason: model.reason.trim(),
      ...(this.positiveDelta() ? { expiresOn: model.expiresOn } : {}),
    };
  }

  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const problem = problemOf(error);
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    if (status === 400 && problem?.errors?.length) {
      const mapped: ValidationError.WithOptionalFieldTree[] = [];
      for (const item of problem.errors) {
        const field = this.#fieldFor(item.field);
        if (field) mapped.push({ kind: 'server', message: item.message, fieldTree: field });
        else this.#toast.error(item.message);
      }
      return mapped;
    }
    this.#toast.error(problemMessage(error));
    return undefined;
  }

  #fieldFor(apiField: string): FieldTree<unknown> | null {
    const fields: Record<string, FieldTree<unknown>> = {
      productId: this.form.productId,
      countedStock: this.form.countedStock,
      reason: this.form.reason,
      expiresOn: this.form.expiresOn,
    };
    return fields[apiField] ?? null;
  }
}
