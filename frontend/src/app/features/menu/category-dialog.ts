import { HttpErrorResponse } from '@angular/common/http';
import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FieldTree, FormField, SchemaPath, ValidationError, form, maxLength, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { ConfirmDialog } from '../inventory/confirm-dialog';
import { Category } from './product.model';
import { ProductsService } from './products.service';

export const CATEGORY_NAME_REQUIRED = 'Ingresa el nombre de la categoría.';
/** Longitud máxima de category.name (docs/02-modelo-datos.md). */
export const CATEGORY_NAME_MAX = 40;
export const CATEGORY_DESCRIPTION_MAX = 120;

interface CategoryFormModel {
  name: string;
  description: string;
  active: boolean;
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
  readonly pageMode = input(false);
  readonly changed = output<void>();
  readonly closed = output<void>();

  protected readonly busy = signal(false);
  protected readonly productCounts = signal<Readonly<Record<number, number>>>({});
  protected readonly activeCategoryCount = computed(() => this.categories().filter((category) => this.isActive(category)).length);
  protected readonly classifiedProductCount = computed(() =>
    Object.values(this.productCounts()).reduce((total, count) => total + count, 0),
  );
  /** Categoría que se está renombrando (null = ninguna). */
  protected readonly editingId = signal<number | null>(null);
  /** Categoría pendiente de confirmar su eliminación. */
  protected readonly pendingDelete = signal<Category | null>(null);

  protected readonly newModel = signal<CategoryFormModel>({ name: '', description: '', active: true });
  protected readonly newForm = form(this.newModel, (p) => {
    nameRules(p.name);
    maxLength(p.description, CATEGORY_DESCRIPTION_MAX, { message: `Máximo ${CATEGORY_DESCRIPTION_MAX} caracteres.` });
  });
  protected readonly editModel = signal<CategoryFormModel>({ name: '', description: '', active: true });
  protected readonly editForm = form(this.editModel, (p) => {
    nameRules(p.name);
    maxLength(p.description, CATEGORY_DESCRIPTION_MAX, { message: `Máximo ${CATEGORY_DESCRIPTION_MAX} caracteres.` });
  });

  #countRequestId = 0;

  constructor() {
    effect(() => {
      void this.#loadProductCounts(this.categories());
    });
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
        const model = this.newModel();
        const created = await this.#products.createCategoryWithDetails(model.name.trim(), model.description.trim());
        this.newModel.set({ name: '', description: '', active: true });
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
    this.editModel.set({ name: category.name, description: category.description ?? '', active: category.active !== false });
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
        const model = this.editModel();
        const renamed = await this.#products.updateCategory(id, {
          name: model.name.trim(),
          description: model.description.trim(),
          active: model.active,
        });
        this.editingId.set(null);
        this.#toast.success(`Categoría «${renamed.name}» actualizada.`);
        this.changed.emit();
        return undefined;
      } catch (e) {
        return this.#serverErrors(e, this.editForm.name);
      } finally {
        this.busy.set(false);
      }
    });
  }

  protected isActive(category: Category): boolean {
    return category.active !== false;
  }

  protected categoryCount(categoryId: number): number | null {
    return this.productCounts()[categoryId] ?? null;
  }

  protected async toggleActive(category: Category): Promise<void> {
    this.busy.set(true);
    const active = !this.isActive(category);
    try {
      await this.#products.updateCategory(category.id, {
        name: category.name,
        description: category.description ?? '',
        active,
      });
      this.#toast.success(active ? `Categoría «${category.name}» activada.` : `Categoría «${category.name}» desactivada.`);
      this.changed.emit();
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async #loadProductCounts(categories: readonly Category[]): Promise<void> {
    const requestId = ++this.#countRequestId;
    if (categories.length === 0) {
      this.productCounts.set({});
      return;
    }
    try {
      const counts = await Promise.all(
        categories.map(async (category) => {
          const page = await this.#products.list({ q: '', categoryId: category.id, state: null, page: 0, size: 1 });
          return [category.id, page.totalElements] as const;
        }),
      );
      if (requestId === this.#countRequestId) this.productCounts.set(Object.fromEntries(counts));
    } catch {
      if (requestId === this.#countRequestId) this.productCounts.set({});
    }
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
