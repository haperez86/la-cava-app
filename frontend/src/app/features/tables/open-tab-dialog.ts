import { CdkTrapFocus } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, output, signal } from '@angular/core';
import { FieldTree, FormField, ValidationError, form, maxLength, required, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { CustomerTab } from './tables.model';
import { TablesService } from './tables.service';

/** Largo máximo del nombre del cliente (docs/03-api.md, HU-35). */
export const TAB_NAME_MAX_LENGTH = 80;
export const TAB_NAME_REQUIRED = 'Escribe el nombre del cliente.';
export const TAB_NAME_TOO_LONG = `Máximo ${TAB_NAME_MAX_LENGTH} caracteres.`;

/** "Ticket 7". */
export function ticketText(ticketNumber: number): string {
  return `Ticket ${ticketNumber}`;
}

/**
 * Diálogo "Abrir cuenta" (LCV-HU-37 CA1): pide el nombre del cliente (obligatorio, 1 a 80 caracteres, Signal Forms) y,
 * al crear la cuenta (`POST /tables/tabs`), muestra el ticket asignado con "Agregar pedido".
 */
@Component({
  selector: 'app-open-tab-dialog',
  imports: [CdkTrapFocus, FormField],
  templateUrl: './open-tab-dialog.html',
  styleUrl: './open-tab-dialog.scss',
  host: { '(document:keydown.escape)': 'close()' },
})
export class OpenTabDialog {
  readonly #tables = inject(TablesService);
  readonly #toast = inject(ToastService);

  /** La cuenta se creó (el padre refresca su lista). */
  readonly created = output<CustomerTab>();
  /** El mesero quiere agregar el primer pedido a la cuenta recién creada. */
  readonly addOrder = output<CustomerTab>();
  readonly closed = output<void>();

  protected readonly submitting = signal(false);
  /** Cuenta recién creada: el diálogo pasa a mostrar su ticket. */
  protected readonly tab = signal<CustomerTab | null>(null);
  protected readonly ticket = ticketText;

  protected readonly model = signal({ customerName: '' });
  protected readonly tabForm = form(this.model, (p) => {
    required(p.customerName, { message: TAB_NAME_REQUIRED });
    // Un nombre de solo espacios cuenta como vacío (el backend recorta antes de validar).
    validate(p.customerName, ({ value }) =>
      value() && !value().trim() ? { kind: 'required', message: TAB_NAME_REQUIRED } : undefined,
    );
    maxLength(p.customerName, TAB_NAME_MAX_LENGTH, { message: TAB_NAME_TOO_LONG });
  });

  #destroyed = false;

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.#destroyed = true));
  }

  protected close(): void {
    if (!this.submitting()) {
      this.closed.emit();
    }
  }

  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected async onSubmit(): Promise<void> {
    if (this.submitting()) {
      return;
    }
    await submit(this.tabForm, async () => {
      this.submitting.set(true);
      try {
        const tab = await this.#tables.openTab(this.model().customerName.trim());
        if (!this.#destroyed) {
          this.tab.set(tab);
          this.created.emit(tab);
        }
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  /** 422 en `customerName` → error en el campo; lo demás → toast. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    const fieldErrors = problemOf(error)?.errors ?? [];
    if (status === 422 && fieldErrors.length) {
      const mapped: ValidationError.WithOptionalFieldTree[] = [];
      for (const { field, message } of fieldErrors) {
        if (field === 'customerName') {
          mapped.push({ kind: 'server', message, fieldTree: this.tabForm.customerName });
        } else {
          this.#toast.error(message);
        }
      }
      return mapped;
    }
    this.#toast.error(problemMessage(error));
    return undefined;
  }
}
