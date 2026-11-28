import { HttpErrorResponse } from '@angular/common/http';
import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, inject, input, output, signal } from '@angular/core';
import { FieldTree, FormField, SchemaPath, ValidationError, form, maxLength, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { ConfirmDialog } from '../inventory/confirm-dialog';
import { Category } from './product.model';
import { ProductsService } from './products.service';

export const CATEGORY_NAME_REQUIRED = 'Ingresa el nombre de la categoría.';
/** Longitud máxima de category.name (docs/02-modelo-datos.md). */
export const CATEGORY_NAME_MAX = 40;

interface NameModel {
  name: string;
}

/** Valida nombre obligatorio (sin contar espacios) y máximo 40; compartido por "agregar" y "renombrar". */
function nameRules(path: SchemaPath<string>): void {
  validate(path, ({ value }) => (value().trim() ? null : { kind: 'required', message: CATEGORY_NAME_REQUIRED }));
  maxLength(path, CATEGORY_NAME_MAX, { message: `Máximo ${CATEGORY_NAME_MAX} caracteres.` });
}

/**
 * Diálogo "Categorías" del Menú (LCV-HU-22, D57): lista, crea, renombra y elimina. No guarda estado de la lista:
 * emite `changed` tras cada cambio y el padre recarga las categorías que le pasa por `categories`.
 */
@Component({
  selector: 'app-category-dialog',
  imports: [FormField, CdkTrapFocus, ConfirmDialog],
  templateUrl: './category-dialog.html',
  styleUrl: './category-dialog.scss',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class CategoryDialog {
  readonly #products = inject(ProductsService);
  readonly #toast = inject(ToastService);

  readonly categories = input.required<readonly Category[]>();
  readonly changed = output<void>();
  readonly closed = output<void>();

  protected readonly busy = signal(false);
  /** Categoría que se está renombrando (null = ninguna). */
  protected readonly editingId = signal<number | null>(null);
  /** Categoría pendiente de confirmar su eliminación. */
  protected readonly pendingDelete = signal<Category | null>(null);

  protected readonly newModel = signal<NameModel>({ name: '' });
  protected readonly newForm = form(this.newModel, (p) => nameRules(p.name));
  protected readonly editModel = signal<NameModel>({ name: '' });
  protected readonly editForm = form(this.editModel, (p) => nameRules(p.name));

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
        const created = await this.#products.createCategory(this.newModel().name.trim());
        this.newModel.set({ name: '' });
        this.newForm().reset();
        this.#toast.success(`Categoría «${created.name}» creada.`);
        this.changed.emit();
        return undefined;
      } catch (e) {
        return this.#serverErrors(e, this.newForm.name);
      } finally {
        this.busy.set(false);
      }
    });
  }

  protected startEdit(category: Category): void {
    this.editModel.set({ name: category.name });
    this.editForm().reset();
    this.editingId.set(category.id);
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
        const renamed = await this.#products.renameCategory(id, this.editModel().name.trim());
        this.editingId.set(null);
        this.#toast.success(`Categoría renombrada a «${renamed.name}».`);
        this.changed.emit();
        return undefined;
      } catch (e) {
        return this.#serverErrors(e, this.editForm.name);
      } finally {
        this.busy.set(false);
      }
    });
  }

  protected askDelete(category: Category): void {
    this.pendingDelete.set(category);
  }

  protected cancelDelete(): void {
    this.pendingDelete.set(null);
  }

  /** CA2: con productos asociados el backend responde 409 y su mensaje se muestra en un toast. */
  protected async confirmDelete(): Promise<void> {
    const category = this.pendingDelete();
    if (category === null) {
      return;
    }
    this.busy.set(true);
    try {
      await this.#products.deleteCategory(category.id);
      this.#toast.success(`Categoría «${category.name}» eliminada.`);
      this.changed.emit();
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.pendingDelete.set(null);
      this.busy.set(false);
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
