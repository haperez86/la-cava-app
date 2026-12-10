import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormField, ValidationError, applyEach, form, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { normalizeControlUnit } from './control-unit';
import { ProductsService } from './products.service';
import { Recipe, RecipeService } from './recipe.service';

export const RECIPE_EMPTY_NOTICE = 'Sin receta: este producto se vende sin descontar ingredientes';
export const RECIPE_INGREDIENT_REQUIRED = 'Selecciona el insumo.';
export const RECIPE_QUANTITY_INVALID = 'La cantidad debe ser un número entero mayor que cero.';
export const RECIPE_DUPLICATED = 'Este insumo ya está en la receta.';
export const RECIPE_SAVED = 'Receta guardada.';

interface RecipeLineModel {
  /** Id del insumo como texto (valor del <select>); '' = sin elegir. */
  ingredientId: string;
  quantity: number;
}

interface RecipeModel {
  lines: RecipeLineModel[];
}

interface IngredientOption {
  readonly id: number;
  readonly name: string;
  readonly unit: string;
}

const PAGE_SIZE = 100;

/**
 * Editor de la receta de un producto sin control de existencias (Fase de Recetas, S3). El PUT reemplaza
 * todas las líneas; guardar sin líneas quita la receta. No hay estado «validada»: existe al guardarse.
 */
@Component({
  selector: 'app-recipe-editor',
  imports: [FormField],
  templateUrl: './recipe-editor.html',
  styleUrl: './recipe-editor.scss',
})
export class RecipeEditor implements OnInit {
  readonly #recipes = inject(RecipeService);
  readonly #products = inject(ProductsService);
  readonly #toast = inject(ToastService);

  readonly productId = input.required<number>();
  /** Si no está vacío, el editor se muestra deshabilitado con este mensaje (p. ej. el producto es un combo). */
  readonly disabledReason = input('');
  /** El producto está marcado «Requiere receta»: cambia el aviso de receta vacía. */
  readonly requiresRecipe = input(false);
  /** Emite si el producto tiene receta tras cargar o guardar. */
  readonly hasRecipe = output<boolean>();

  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  protected readonly saving = signal(false);
  /** Error de negocio del backend (422/400) mostrado dentro del formulario. */
  protected readonly serverError = signal('');
  protected readonly ingredients = signal<readonly IngredientOption[]>([]);

  protected readonly model = signal<RecipeModel>({ lines: [] });
  protected readonly recipeForm = form(this.model, (p) => {
    applyEach(p.lines, (line) => {
      validate(line.ingredientId, ({ value }) =>
        value() === '' ? { kind: 'required', message: RECIPE_INGREDIENT_REQUIRED } : null,
      );
      validate(line.ingredientId, ({ value, valueOf }) => {
        const id = value();
        if (id === '') return null;
        const repeated = valueOf(p.lines).filter((other) => other.ingredientId === id).length > 1;
        return repeated ? { kind: 'duplicate', message: RECIPE_DUPLICATED } : null;
      });
      validate(line.quantity, ({ value }) =>
        Number.isInteger(value()) && value() > 0 ? null : { kind: 'quantity', message: RECIPE_QUANTITY_INVALID },
      );
    });
  });

  /** Un insumo ya presente en la receta pero ausente de la lista (p. ej. inactivo) conserva su nombre y unidad. */
  readonly #extraOptions = signal<readonly IngredientOption[]>([]);
  protected readonly options = computed(() => {
    const own = this.productId();
    const known = new Map<number, IngredientOption>();
    for (const option of [...this.#extraOptions(), ...this.ingredients()]) known.set(option.id, option);
    return [...known.values()].filter((option) => option.id !== own);
  });
  protected readonly isEmpty = computed(() => this.model().lines.length === 0);

  async ngOnInit(): Promise<void> {
    try {
      const [recipe] = await Promise.all([this.#recipes.get(this.productId()), this.#loadIngredients()]);
      this.#apply(recipe);
      this.hasRecipe.emit(!this.isEmpty());
    } catch (e) {
      this.loadError.set(problemMessage(e));
    } finally {
      this.loading.set(false);
    }
  }

  /** Unidad del insumo elegido (solo lectura); vacía mientras no se elige. */
  protected unitOf(ingredientId: string): string {
    return this.options().find((option) => String(option.id) === ingredientId)?.unit ?? '';
  }

  protected addLine(): void {
    this.model.update((m) => ({ lines: [...m.lines, { ingredientId: '', quantity: 1 }] }));
  }

  protected removeLine(index: number): void {
    this.model.update((m) => ({ lines: m.lines.filter((_, i) => i !== index) }));
    this.serverError.set('');
  }

  protected async save(): Promise<void> {
    this.serverError.set('');
    await submit(this.recipeForm, async () => {
      this.saving.set(true);
      try {
        const lines = this.model().lines.map((l) => ({ ingredientId: Number(l.ingredientId), quantity: l.quantity }));
        this.#apply(await this.#recipes.save(this.productId(), lines));
        this.hasRecipe.emit(!this.isEmpty());
        this.#toast.success(RECIPE_SAVED);
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.saving.set(false);
      }
    });
  }

  async #loadIngredients(): Promise<void> {
    const all: IngredientOption[] = [];
    let page = 0;
    let totalPages = 1;
    while (page < totalPages) {
      const result = await this.#products.list({ q: '', categoryId: null, tracksStock: true, page, size: PAGE_SIZE });
      for (const p of result.content) {
        all.push({ id: p.id, name: p.name, unit: normalizeControlUnit(p.controlUnit) });
      }
      totalPages = result.totalPages;
      page += 1;
    }
    this.ingredients.set(all);
  }

  #apply(recipe: Recipe): void {
    this.#extraOptions.set(
      recipe.lines.map((l) => ({ id: l.ingredientId, name: l.ingredientName, unit: l.unit })),
    );
    this.model.set({
      lines: recipe.lines.map((l) => ({ ingredientId: String(l.ingredientId), quantity: l.quantity })),
    });
  }

  /** 422 (negocio) y 400 con `detail` se muestran en el formulario; nunca `alert()`. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    const message = problemMessage(error);
    if (status === 422 || status === 400) {
      const first = problemOf(error)?.errors?.[0]?.message;
      this.serverError.set(problemOf(error)?.detail ? message : (first ?? message));
    } else {
      this.#toast.error(message);
    }
    return undefined;
  }
}
