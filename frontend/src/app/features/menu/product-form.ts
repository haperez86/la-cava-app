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
import { CONTROL_UNITS, normalizeControlUnit } from './control-unit';
import { Category, CreateProductRequest, Product, ProductRequest } from './product.model';
import { ProductsService } from './products.service';
import { RecipeEditor } from './recipe-editor';

export const SEASON_UNTIL_REQUIRED = 'Indica hasta qué fecha está disponible la temporada.';
export const LOT_EXPIRY_REQUIRED = 'Indica la fecha de vencimiento del lote.';
export const LOT_QUANTITY_INTEGER = 'La cantidad debe ser un número entero.';
export const DUPLICATE_NAME_DETAIL = 'Ya existe un producto con ese nombre.';
export const LOT_EXPIRY_PAST = 'El vencimiento no puede ser anterior a hoy.';

interface ProductFormModel {
  name: string;
  /** Id de la categoría como texto (valor del <select>); '' = sin elegir. */
  categoryId: string;
  price: number;
  /** Se vende en el Menú; desmarcado = insumo solo de Inventario. */
  sellable: boolean;
  /** Inventario controla su existencia; desmarcado = combo que se vende sin stock. */
  tracksStock: boolean;
  controlUnit: string;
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
  controlUnit: 'Unidad',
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
  imports: [FormField, RecipeEditor],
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

  protected readonly model = signal<ProductFormModel>({ ...EMPTY_MODEL });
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
        controlUnit,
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
    }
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
    return {
      name: m.name.trim(),
      categoryId: Number(m.categoryId),
      price: m.price,
      sellable: m.sellable,
      tracksStock: m.tracksStock,
      controlUnit: normalizeControlUnit(m.controlUnit),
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
      controlUnit: f.controlUnit,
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
