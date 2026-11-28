import { HttpErrorResponse } from '@angular/common/http';
import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, inject, output, signal } from '@angular/core';
import { FieldTree, FormField, SchemaPath, ValidationError, form, maxLength, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { ConfirmDialog } from './confirm-dialog';
import { OutputType } from './inventory.model';
import { InventoryService } from './inventory.service';

export const OUTPUT_TYPE_NAME_REQUIRED = 'Ingresa el nombre del tipo de salida.';
/** Longitud máxima de output_type.name (docs/03-api.md, D58). */
export const OUTPUT_TYPE_NAME_MAX = 40;

interface NameModel {
  name: string;
}

function nameRules(path: SchemaPath<string>): void {
  validate(path, ({ value }) => (value().trim() ? null : { kind: 'required', message: OUTPUT_TYPE_NAME_REQUIRED }));
  maxLength(path, OUTPUT_TYPE_NAME_MAX, { message: `Máximo ${OUTPUT_TYPE_NAME_MAX} caracteres.` });
}

/**
 * Diálogo "Tipos de salida" del Inventario (LCV-HU-25 CA1, D53, D58): lista, crea, renombra,
 * activa/desactiva y elimina. Un tipo con movimientos no se elimina (409): solo se desactiva.
 */
@Component({
  selector: 'app-output-type-dialog',
  imports: [FormField, CdkTrapFocus, ConfirmDialog],
  templateUrl: './output-type-dialog.html',
  styleUrl: './output-type-dialog.scss',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class OutputTypeDialog {
  readonly #inventory = inject(InventoryService);
  readonly #toast = inject(ToastService);

  readonly closed = output<void>();

  protected readonly types = signal<readonly OutputType[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly editingId = signal<number | null>(null);
  protected readonly pendingDelete = signal<OutputType | null>(null);

  protected readonly newModel = signal<NameModel>({ name: '' });
  protected readonly newForm = form(this.newModel, (p) => nameRules(p.name));
  protected readonly editModel = signal<NameModel>({ name: '' });
  protected readonly editForm = form(this.editModel, (p) => nameRules(p.name));

  constructor() {
    void this.#load();
  }

  protected onEscape(): void {
    if (this.pendingDelete() === null && !this.busy()) {
      this.closed.emit();
    }
  }

  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected async onCreate(): Promise<void> {
    await submit(this.newForm, async () => {
      this.busy.set(true);
      try {
        const created = await this.#inventory.createOutputType(this.newModel().name.trim());
        this.newModel.set({ name: '' });
        this.newForm().reset();
        this.#toast.success(`Tipo de salida «${created.name}» creado.`);
        await this.#load();
        return undefined;
      } catch (e) {
        return this.#serverErrors(e, this.newForm.name);
      } finally {
        this.busy.set(false);
      }
    });
  }

  protected startEdit(type: OutputType): void {
    this.editModel.set({ name: type.name });
    this.editForm().reset();
    this.editingId.set(type.id);
  }

  protected cancelEdit(): void {
    this.editingId.set(null);
  }

  protected async onRename(): Promise<void> {
    const id = this.editingId();
    if (id === null) {
      return;
    }
    await submit(this.editForm, async () => {
      this.busy.set(true);
      try {
        const renamed = await this.#inventory.renameOutputType(id, this.editModel().name.trim());
        this.editingId.set(null);
        this.#toast.success(`Tipo de salida renombrado a «${renamed.name}».`);
        await this.#load();
        return undefined;
      } catch (e) {
        return this.#serverErrors(e, this.editForm.name);
      } finally {
        this.busy.set(false);
      }
    });
  }

  protected async toggleActive(type: OutputType): Promise<void> {
    this.busy.set(true);
    try {
      const updated = await this.#inventory.setOutputTypeActive(type.id, !type.active);
      this.#toast.success(`Tipo de salida «${updated.name}» ${updated.active ? 'activado' : 'desactivado'}.`);
      await this.#load();
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  protected askDelete(type: OutputType): void {
    this.pendingDelete.set(type);
  }

  protected cancelDelete(): void {
    this.pendingDelete.set(null);
  }

  /** CA2: con movimientos el backend responde 409 y su mensaje se muestra en un toast. */
  protected async confirmDelete(): Promise<void> {
    const type = this.pendingDelete();
    if (type === null) {
      return;
    }
    this.busy.set(true);
    try {
      await this.#inventory.deleteOutputType(type.id);
      this.#toast.success(`Tipo de salida «${type.name}» eliminado.`);
      await this.#load();
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.pendingDelete.set(null);
      this.busy.set(false);
    }
  }

  async #load(): Promise<void> {
    try {
      this.types.set(await this.#inventory.outputTypes());
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.loading.set(false);
    }
  }

  /** 409 (duplicado) y 400 (validación del servidor) → error en el campo; lo demás → toast. */
  #serverErrors(error: unknown, field: FieldTree<unknown>): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    const fieldErrors = problemOf(error)?.errors;
    if (status === 409 || (status === 400 && fieldErrors?.length)) {
      const message = status === 400 ? fieldErrors![0].message : problemMessage(error);
      return [{ kind: 'server', message, fieldTree: field }];
    }
    this.#toast.error(problemMessage(error));
    return undefined;
  }
}
