import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, Injector, OnInit, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import {
  FieldTree,
  FormField,
  ValidationError,
  form,
  maxLength,
  min,
  required,
  submit,
  validate,
} from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { businessToday } from '../../shared/dates/business-date';
import { CONTROL_UNITS, DEFAULT_CONTROL_UNIT, PORTION_UNIT_LABELS, normalizeControlUnit } from './control-unit';
import { Category, CreateProductRequest, PortionKind, Product, ProductRequest } from './product.model';
import { ProductsService } from './products.service';
import { ComboEditor } from './combo-editor';
import { RecipeEditor } from './recipe-editor';

export const SEASON_UNTIL_REQUIRED = 'Indica hasta qué fecha está disponible la temporada.';
export const LOT_EXPIRY_REQUIRED = 'Indica la fecha de vencimiento del lote.';
export const LOT_QUANTITY_INTEGER = 'La cantidad debe ser un número entero.';
export const DUPLICATE_NAME_DETAIL = 'Ya existe un producto con ese nombre.';
export const LOT_EXPIRY_PAST = 'El vencimiento no puede ser anterior a hoy.';
export const PORTIONS_REQUIRED = 'Indica cuántas porciones salen de cada presentación (entero mayor que cero).';
export const COMBO_NEEDS_SAVED_NO_STOCK = 'Guarda el producto sin control de existencias para configurar su composición.';
export const RECIPE_BLOCKS_COMBO = 'Este producto tiene receta propia; quítala para configurarlo como combo.';
export const COMBO_BLOCKS_RECIPE = 'Este producto es un combo con componentes; quita la composición para darle receta.';
export const SHOTS_REQUIRED = 'Indica cuántos shots salen de cada presentación (entero mayor que cero).';

/** Tipo de control del stock: unidades (como siempre), porciones o shots enteros (P8). */
export type ControlMode = 'UNIT' | PortionKind;

interface ProductFormModel {
  name: string;
  /** Id de la categoría como texto (valor del <select>); '' = sin elegir. */
  categoryId: string;
  price: number;
  /** Se vende en el Menú; desmarcado = insumo solo de Inventario. */
  sellable: boolean;
  /** Inventario controla su existencia; desmarcado = combo que se vende sin stock. */
  tracksStock: boolean;
  /** Sin receta configurada el producto no se puede vender; solo con tracksStock=false y sin ser combo. */
  requiresRecipe: boolean;
  controlUnit: string;
  /** 'UNIT' = unidad de control libre; 'PORTION'/'SHOT' = stock en porciones o shots enteros. */
  controlMode: ControlMode;
  /** null = vacío; solo aplica con porciones o shots. */
  portionsPerPresentation: number | null;
  purchasePresentation: string;
  purchaseCost: number | null;
  supplier: string;
  description: string;
  /** null = vacío (sin mínimo). */
  minStock: number | null;
  seasonName: string;
  seasonUntil: string;
  lotQuantity: number;
  lotExpiresOn: string;
}

const EMPTY_MODEL: ProductFormModel = {
  name: '',
  categoryId: '',
  price: 0,
  sellable: true,
  tracksStock: true,
  requiresRecipe: false,
  controlUnit: DEFAULT_CONTROL_UNIT,
  controlMode: 'UNIT',
  portionsPerPresentation: null,
  purchasePresentation: '',
  purchaseCost: null,
  supplier: '',
  description: '',
  minStock: null,
  seasonName: '',
  seasonUntil: '',
  lotQuantity: 0,
  lotExpiresOn: '',
};

const hasText = (value: string) => value.trim() !== '';
/** Un input numérico vacío deja NaN en el modelo: se trata como "sin valor". */
const hasQuantity = (value: number) => Number.isFinite(value) && value > 0;
const hasMinStock = (value: number | null): value is number => value !== null && Number.isFinite(value);

/** Longitudes máximas de docs/02-modelo-datos.md (product). */
export const MAX_LENGTHS = { name: 60, description: 120, seasonName: 40 } as const;
export const PRICE_REQUIRED = 'Ingresa un precio mayor que cero.';
const maxLengthMessage = (max: number) => `Máximo ${max} caracteres.`;

/**
 * Formulario de alta y edición de productos (LCV-HU-02). Con `product` edita; sin él crea y además
 * ofrece el lote inicial (CA4). Emite `saved` con el producto que devolvió la API.
 */
@Component({
  selector: 'app-product-form',
  imports: [FormField, RecipeEditor, ComboEditor],
  templateUrl: './product-form.html',
  styleUrl: './product-form.scss',
})
export class ProductForm implements OnInit {
  readonly #products = inject(ProductsService);
  readonly #toast = inject(ToastService);
  readonly #host = inject<ElementRef<HTMLElement>>(ElementRef);
  readonly #injector = inject(Injector);

  /** Producto a editar; null para crear uno nuevo. */
  readonly product = input<Product | null>(null);
  readonly categories = input<readonly Category[]>([]);
  /** S17: «Stock mínimo» solo se muestra y se envía desde Inventario; el Menú no lo toca. */
  readonly inventoryMode = input(false);
  readonly saved = output<Product>();
  readonly cancelled = output<void>();

  protected readonly editing = computed(() => this.product() !== null);
  protected readonly submitting = signal(false);
  /** HU-23 CA2: secciones desplegables, cerradas por defecto. */
  protected readonly seasonOpen = signal(false);
  protected readonly lotOpen = signal(false);
  /** Opciones canónicas más, si el producto trae una unidad desconocida (p. ej. «Copa»), esa misma para no perderla. */
  protected readonly controlUnits = signal<readonly string[]>(CONTROL_UNITS);

  /** P7: receta y composición de combo son excluyentes; cada editor informa su estado. */
  protected readonly hasRecipe = signal(false);
  protected readonly comboConfigured = signal(false);
  protected readonly comboDisabledReason = computed(() => {
    // El combo solo se configura si el producto GUARDADO ya no controla existencias.
    if (this.product()?.tracksStock !== false) return COMBO_NEEDS_SAVED_NO_STOCK;
    return this.hasRecipe() ? RECIPE_BLOCKS_COMBO : '';
  });
  protected readonly recipeDisabledReason = computed(() => (this.comboConfigured() ? COMBO_BLOCKS_RECIPE : ''));
  /** «Requiere receta» solo aplica a productos simples que no controlan existencias (no combos). */
  protected readonly canRequireRecipe = computed(
    () => !this.model().tracksStock && !this.product()?.isCombo && !this.comboConfigured(),
  );

  /** Error de negocio (422) del backend, mostrado dentro del formulario sin cerrarlo. */
  protected readonly serverError = signal('');

  protected readonly model = signal<ProductFormModel>({ ...EMPTY_MODEL });
  /** Etiqueta de la razón según el tipo; vacía si el control es por unidades. */
  protected readonly portionLabels = computed(() => {
    const { controlMode: mode, tracksStock } = this.model();
    if (!tracksStock) return null;
    return mode === 'SHOT'
      ? { ratio: 'Shots por presentación', unit: 'shots' }
      : mode === 'PORTION'
        ? { ratio: 'Porciones por presentación', unit: 'porciones' }
        : null;
  });
  protected readonly productForm = form(this.model, (p) => {
    required(p.name, { message: 'Ingresa el nombre del producto.' });
    maxLength(p.name, MAX_LENGTHS.name, { message: maxLengthMessage(MAX_LENGTHS.name) });
    required(p.categoryId, { message: 'Selecciona la categoría.' });
    required(p.controlUnit, { message: 'Selecciona la unidad de control.' });
    maxLength(p.description, MAX_LENGTHS.description, { message: maxLengthMessage(MAX_LENGTHS.description) });
    maxLength(p.seasonName, MAX_LENGTHS.seasonName, { message: maxLengthMessage(MAX_LENGTHS.seasonName) });
    // Precio > 0 (especificación §2); 0 inicial o vacío (NaN) cuentan como faltante.
    validate(p.price, ({ value }) => (hasQuantity(value()) ? null : { kind: 'price', message: PRICE_REQUIRED }));
    // S17: el mínimo es opcional y solo existe en Inventario; vacío = sin mínimo.
    validate(p.minStock, ({ value }) => {
      const stock = value();
      if (!this.inventoryMode() || !hasMinStock(stock)) return null;
      if (stock < 0) return { kind: 'min', message: 'El stock mínimo no puede ser negativo.' };
      return Number.isInteger(stock)
        ? null
        : { kind: 'integer', message: 'El stock mínimo debe ser un número entero.' };
    });
    // P8: con porciones o shots, la razón por presentación es obligatoria y entera (> 0).
    validate(p.portionsPerPresentation, ({ value, valueOf }) => {
      const mode = valueOf(p.controlMode);
      if (mode === 'UNIT' || !valueOf(p.tracksStock)) return null;
      const ratio = value();
      return ratio !== null && Number.isInteger(ratio) && ratio > 0
        ? null
        : { kind: 'portions', message: mode === 'SHOT' ? SHOTS_REQUIRED : PORTIONS_REQUIRED };
    });
    validate(p.purchaseCost, ({ value }) => {
      const cost = value();
      return cost !== null && Number.isFinite(cost) && cost < 0
        ? { kind: 'min', message: 'El costo de compra no puede ser negativo.' }
        : null;
    });

    // CA2: con nombre de temporada, "disponible hasta" es obligatoria.
    required(p.seasonUntil, {
      message: SEASON_UNTIL_REQUIRED,
      when: ({ valueOf }) => valueOf(p.sellable) && hasText(valueOf(p.seasonName)),
    });

    // CA4: solo al crear; con cantidad, el vencimiento es obligatorio y ≥ hoy (America/Bogota).
    validate(p.lotQuantity, ({ value }) =>
      Number.isFinite(value()) && !Number.isInteger(value()) ? { kind: 'integer', message: LOT_QUANTITY_INTEGER } : null,
    );
    min(p.lotQuantity, 0, { message: 'La cantidad no puede ser negativa.' });
    required(p.lotExpiresOn, {
      message: LOT_EXPIRY_REQUIRED,
      when: ({ valueOf }) => !this.editing() && valueOf(p.tracksStock) && hasQuantity(valueOf(p.lotQuantity)),
    });
    validate(p.lotExpiresOn, ({ value, valueOf }) =>
      !this.editing() && hasQuantity(valueOf(p.lotQuantity)) && value() !== '' && value() < businessToday()
        ? { kind: 'past', message: LOT_EXPIRY_PAST }
        : null,
    );
  });

  /** Títulos de los toggles: resumen de lo cargado para que nada se envíe sin que el usuario lo vea. */
  protected readonly seasonTitle = computed(() => {
    const m = this.model();
    const name = m.seasonName.trim();
    return name ? `Temporada · ${name}${m.seasonUntil ? ` hasta ${m.seasonUntil}` : ''}` : 'Temporada';
  });
  protected readonly lotTitle = computed(() => {
    const m = this.model();
    return hasQuantity(m.lotQuantity)
      ? `Lote inicial · ${m.lotQuantity} u.${m.lotExpiresOn ? `, vence ${m.lotExpiresOn}` : ''}`
      : 'Lote inicial';
  });

  ngOnInit(): void {
    const product = this.product();
    if (product) {
      const controlUnit = normalizeControlUnit(product.controlUnit);
      if (!CONTROL_UNITS.some((unit) => unit === controlUnit)) {
        this.controlUnits.set([...CONTROL_UNITS, controlUnit]);
      }
      this.model.set({
        ...EMPTY_MODEL,
        name: product.name,
        categoryId: String(product.categoryId),
        price: product.price,
        sellable: product.sellable !== false,
        tracksStock: product.tracksStock !== false,
        requiresRecipe: product.requiresRecipe === true,
        controlUnit,
        controlMode: product.portionKind ?? 'UNIT',
        portionsPerPresentation: product.portionKind ? (product.portionsPerPresentation ?? null) : null,
        purchasePresentation: product.purchasePresentation ?? '',
        purchaseCost: product.purchaseCost ?? null,
        supplier: product.supplier ?? '',
        description: product.description ?? '',
        // 0 = sin mínimo: se muestra vacío.
        minStock: product.minStock > 0 ? product.minStock : null,
        seasonName: product.seasonName ?? '',
        seasonUntil: product.seasonUntil ?? '',
      });
      this.seasonOpen.set(!!product.seasonName);
      this.comboConfigured.set(product.comboConfigured === true);
    }
  }

  /** Al activar el control de existencias, «Requiere receta» deja de aplicar y se desmarca. */
  protected onTracksStockChange(checked: boolean): void {
    if (checked) this.model.update((m) => ({ ...m, requiresRecipe: false }));
  }

  /** Al elegir porciones/shots la unidad la fija el backend; al volver a unidades se restablece la predeterminada. */
  protected onControlModeChange(mode: ControlMode): void {
    this.model.update((m) => ({
      ...m,
      controlMode: mode,
      controlUnit: mode === 'UNIT' ? DEFAULT_CONTROL_UNIT : PORTION_UNIT_LABELS[mode],
      portionsPerPresentation: mode === 'UNIT' ? null : m.portionsPerPresentation,
    }));
  }

  /** Primer error visible de un campo (tras tocarlo o al intentar guardar). */
  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected async onSubmit(): Promise<void> {
    await this.#submit();
    // HU-23 CA2/CA3: un error en una sección colapsada la abre para que sea visible.
    const f = this.productForm;
    if ([f.seasonName, f.seasonUntil].some((x) => x().errors().length)) this.seasonOpen.set(true);
    if ([f.lotQuantity, f.lotExpiresOn].some((x) => x().errors().length)) this.lotOpen.set(true);
    // Foco al primer campo con error, ya visible.
    afterNextRender(
      () => this.#host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"], .field-error')
        ?.closest('.field')?.querySelector<HTMLElement>('input, select')?.focus(),
      { injector: this.#injector },
    );
  }

  async #submit(): Promise<void> {
    await submit(this.productForm, async () => {
      this.serverError.set('');
      this.submitting.set(true);
      try {
        const product = this.editing()
          ? await this.#products.update(this.product()!.id, this.#requestBody())
          : await this.#products.create(this.#createBody());
        this.saved.emit(product);
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  #requestBody(): ProductRequest {
    const m = this.model();
    const inventory = this.inventoryMode();
    // Un insumo no lleva temporada (Inventario). Desde el Menú la temporada no se edita: se reenvía la guardada.
    const seasonName = inventory ? (m.sellable ? m.seasonName.trim() : '') : this.product()?.seasonName?.trim() ?? '';
    const seasonUntil = inventory ? m.seasonUntil : this.product()?.seasonUntil ?? '';
    // HU-23 CA1: el ícono ya no se edita; al editar se reenvía el actual para que el PUT no lo borre.
    const icon = this.product()?.icon;
    // P8: porciones/shots solo con control de existencias; el backend fija la unidad («Porción»/«Shot»).
    const portionKind: PortionKind | null = m.tracksStock && m.controlMode !== 'UNIT' ? m.controlMode : null;
    return {
      name: m.name.trim(),
      categoryId: Number(m.categoryId),
      price: m.price,
      sellable: m.sellable,
      tracksStock: m.tracksStock,
      requiresRecipe: this.canRequireRecipe() && m.requiresRecipe,
      controlUnit: portionKind ? PORTION_UNIT_LABELS[portionKind] : normalizeControlUnit(m.controlUnit),
      portionKind,
      portionsPerPresentation: portionKind ? m.portionsPerPresentation : null,
      // Menú no muestra los datos de compra: se omiten y el backend conserva los guardados (docs/03-api.md).
      ...(inventory
        ? {
            purchasePresentation: m.purchasePresentation.trim(),
            purchaseCost: m.purchaseCost !== null && Number.isFinite(m.purchaseCost) ? m.purchaseCost : null,
            supplier: m.supplier.trim(),
          }
        : {}),
      description: m.description.trim(),
      ...(icon ? { icon } : {}),
      // Inventario: vacío = sin mínimo = 0. Menú: no se envía y el backend conserva el valor guardado.
      ...(inventory ? { minStock: hasMinStock(m.minStock) ? m.minStock : 0 } : {}),
      seasonName: seasonName || null,
      seasonUntil: seasonName ? seasonUntil : null,
    };
  }

  #createBody(): CreateProductRequest {
    const m = this.model();
    const body = this.#requestBody();
    // Un producto que no controla existencias no lleva lote inicial.
    return m.tracksStock && hasQuantity(m.lotQuantity)
      ? { ...body, initialLot: { quantity: m.lotQuantity, expiresOn: m.lotExpiresOn } }
      : body;
  }

  /** 409 de nombre duplicado → error en el nombre; otro 409 → toast; 400 → errores por campo; lo demás → toast. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const problem = problemOf(error);
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    if (status === 409 && problemMessage(error) === DUPLICATE_NAME_DETAIL) {
      return [{ kind: 'server', message: problemMessage(error), fieldTree: this.productForm.name }];
    }
    if (status === 400 && problem?.errors?.length) {
      const mapped: ValidationError.WithOptionalFieldTree[] = [];
      for (const { field, message } of problem.errors) {
        const target = this.#fieldFor(field);
        if (target) {
          mapped.push({ kind: 'server', message, fieldTree: target });
        } else {
          this.#toast.error(message);
        }
      }
      return mapped;
    }
    if (status === 422) {
      // Visible dentro del formulario (no se pierde al cerrarse el toast) y también como aviso, como antes.
      this.serverError.set(problemMessage(error));
    }
    this.#toast.error(problemMessage(error));
    return undefined;
  }

  #fieldFor(apiField: string): FieldTree<unknown> | null {
    const f = this.productForm;
    const fields: Record<string, FieldTree<unknown>> = {
      name: f.name,
      categoryId: f.categoryId,
      price: f.price,
      sellable: f.sellable,
      tracksStock: f.tracksStock,
      requiresRecipe: f.requiresRecipe,
      controlUnit: f.controlUnit,
      portionKind: f.controlMode,
      portionsPerPresentation: f.portionsPerPresentation,
      purchasePresentation: f.purchasePresentation,
      purchaseCost: f.purchaseCost,
      supplier: f.supplier,
      description: f.description,
      minStock: f.minStock,
      seasonName: f.seasonName,
      seasonUntil: f.seasonUntil,
      initialLot: f.lotQuantity,
      'initialLot.quantity': f.lotQuantity,
      'initialLot.expiresOn': f.lotExpiresOn,
    };
    return fields[apiField] ?? null;
  }
}
