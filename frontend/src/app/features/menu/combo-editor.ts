import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormField, ValidationError, applyEach, form, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { Combo } from './combo.model';
import { ComboService } from './combo.service';
import { Product, ProductState } from './product.model';
import { ProductsService } from './products.service';

export const COMBO_EMPTY_NOTICE = 'Sin composición: este producto no es un combo.';
export const COMBO_PRODUCT_REQUIRED = 'Selecciona el producto.';
export const COMBO_QUANTITY_INVALID = 'La cantidad debe ser un número entero mayor que cero.';
export const COMBO_COMPONENT_DUPLICATED = 'Este producto ya es un componente del combo.';
export const COMBO_GROUP_NAME_REQUIRED = 'Escribe el nombre del grupo.';
export const COMBO_GROUP_NAME_DUPLICATED = 'Ya hay un grupo con ese nombre.';
export const COMBO_GROUP_OPTIONS_REQUIRED = 'Cada grupo necesita al menos una opción.';
export const COMBO_OPTION_DUPLICATED = 'Este producto ya es una opción del grupo.';
export const COMBO_SAVED = 'Composición guardada.';

interface ComponentModel {
  /** Id del producto como texto (valor del <select>); '' = sin elegir. */
  productId: string;
  quantity: number;
}

interface OptionModel {
  productId: string;
  active: boolean;
}

interface GroupModel {
  name: string;
  options: OptionModel[];
}

interface ComboModel {
  components: ComponentModel[];
  groups: GroupModel[];
}

interface ProductOption {
  readonly id: number;
  readonly name: string;
}

const PAGE_SIZE = 100;

/** Estados que se marcan como «no disponible hoy»; los demás no llevan marca. */
const UNAVAILABLE_LABELS: Partial<Record<ProductState, string>> = {
  INACTIVE: 'Inactivo',
  OUT_OF_SEASON: 'Fuera de temporada',
};

/**
 * Producto elegible como componente u opción: vendible, distinto del combo que se edita y que no sea un combo.
 * Misma regla que `ComboService.requireMember` del backend (422 «no se admiten combos dentro de combos»): allí es
 * combo el producto con composición propia (`comboConfigured`) o el de la categoría «Combos» (`isCombo`, calculado
 * por el backend), aunque aún no tenga composición. El backend sigue siendo la autoridad; esto solo evita ofrecer
 * en pantalla candidatos que el servidor rechazaría.
 */
export function isComboMemberCandidate(product: Product, comboId: number): boolean {
  return product.id !== comboId && product.sellable !== false && !product.comboConfigured && !product.isCombo;
}

/**
 * Editor de la composición de un combo (P7): componentes fijos y grupos de opciones. El PUT reemplaza
 * todo; guardar sin componentes ni grupos quita la composición. Solo se pueden elegir productos vendibles
 * que no sean combos.
 */
@Component({
  selector: 'app-combo-editor',
  imports: [FormField],
  templateUrl: './combo-editor.html',
  styleUrl: './combo-editor.scss',
})
export class ComboEditor implements OnInit {
  readonly #combos = inject(ComboService);
  readonly #products = inject(ProductsService);
  readonly #toast = inject(ToastService);

  readonly productId = input.required<number>();
  /** Si no está vacío, el editor se muestra deshabilitado con este mensaje. */
  readonly disabledReason = input('');
  /** Emite si el combo tiene composición tras cargar o guardar. */
  readonly configured = output<boolean>();

  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  protected readonly saving = signal(false);
  protected readonly attempted = signal(false);
  /** Error de negocio del backend (422/400) mostrado dentro del editor. */
  protected readonly serverError = signal('');
  protected readonly candidates = signal<readonly ProductOption[]>([]);

  protected readonly model = signal<ComboModel>({ components: [], groups: [] });
  protected readonly comboForm = form(this.model, (p) => {
    applyEach(p.components, (line) => {
      validate(line.productId, ({ value }) =>
        value() === '' ? { kind: 'required', message: COMBO_PRODUCT_REQUIRED } : null,
      );
      validate(line.productId, ({ value, valueOf }) => {
        const id = value();
        if (id === '') return null;
        const repeated = valueOf(p.components).filter((other) => other.productId === id).length > 1;
        return repeated ? { kind: 'duplicate', message: COMBO_COMPONENT_DUPLICATED } : null;
      });
      validate(line.quantity, ({ value }) =>
        Number.isInteger(value()) && value() > 0 ? null : { kind: 'quantity', message: COMBO_QUANTITY_INVALID },
      );
    });
    applyEach(p.groups, (group) => {
      validate(group.name, ({ value }) =>
        value().trim() === '' ? { kind: 'required', message: COMBO_GROUP_NAME_REQUIRED } : null,
      );
      validate(group.name, ({ value, valueOf }) => {
        const name = value().trim().toLowerCase();
        if (name === '') return null;
        const repeated = valueOf(p.groups).filter((other) => other.name.trim().toLowerCase() === name).length > 1;
        return repeated ? { kind: 'duplicate', message: COMBO_GROUP_NAME_DUPLICATED } : null;
      });
      validate(group.options, ({ value }) =>
        value().length === 0 ? { kind: 'options', message: COMBO_GROUP_OPTIONS_REQUIRED } : null,
      );
      applyEach(group.options, (option) => {
        validate(option.productId, ({ value }) =>
          value() === '' ? { kind: 'required', message: COMBO_PRODUCT_REQUIRED } : null,
        );
        validate(option.productId, ({ value, valueOf }) => {
          const id = value();
          if (id === '') return null;
          const repeated = valueOf(group.options).filter((other) => other.productId === id).length > 1;
          return repeated ? { kind: 'duplicate', message: COMBO_OPTION_DUPLICATED } : null;
        });
      });
    });
  });

  /** Un producto ya presente en la composición pero ausente del catálogo conserva su nombre. */
  readonly #extraOptions = signal<readonly ProductOption[]>([]);
  protected readonly options = computed(() => {
    const known = new Map<number, ProductOption>();
    for (const option of [...this.#extraOptions(), ...this.candidates()]) known.set(option.id, option);
    return [...known.values()].filter((option) => option.id !== this.productId());
  });
  /** Estado (calculado por el servidor) de TODOS los productos del listado, no solo de los candidatos. */
  readonly #states = signal<ReadonlyMap<number, ProductState>>(new Map());
  protected readonly isEmpty = computed(() => {
    const m = this.model();
    return m.components.length === 0 && m.groups.length === 0;
  });

  async ngOnInit(): Promise<void> {
    try {
      const [combo] = await Promise.all([this.#combos.get(this.productId()), this.#loadCandidates()]);
      this.#apply(combo);
      this.configured.emit(!this.isEmpty());
    } catch (e) {
      this.loadError.set(problemMessage(e));
    } finally {
      this.loading.set(false);
    }
  }

  /** Nombre del producto elegido (o su posición si aún no se elige), para etiquetas accesibles. */
  protected productLabel(productId: string, fallback: string): string {
    return this.options().find((o) => String(o.id) === productId)?.name ?? fallback;
  }

  /** Texto de «no disponible hoy» del producto (valor del <select>), o '' si no lleva marca. */
  protected unavailableLabel(productId: string | number): string {
    const state = this.#states().get(Number(productId));
    return state ? (UNAVAILABLE_LABELS[state] ?? '') : '';
  }

  /** Texto de una opción del selector, con el sufijo de estado si aplica. */
  protected optionText(option: ProductOption): string {
    const label = this.unavailableLabel(option.id);
    return label ? `${option.name} · ${label}` : option.name;
  }

  protected addComponent(): void {
    this.model.update((m) => ({ ...m, components: [...m.components, { productId: '', quantity: 1 }] }));
  }

  protected removeComponent(index: number): void {
    this.model.update((m) => ({ ...m, components: m.components.filter((_, i) => i !== index) }));
    this.serverError.set('');
  }

  protected addGroup(): void {
    this.model.update((m) => ({ ...m, groups: [...m.groups, { name: '', options: [{ productId: '', active: true }] }] }));
  }

  protected removeGroup(index: number): void {
    this.model.update((m) => ({ ...m, groups: m.groups.filter((_, i) => i !== index) }));
    this.serverError.set('');
  }

  protected addOption(groupIndex: number): void {
    this.model.update((m) => ({
      ...m,
      groups: m.groups.map((g, i) =>
        i === groupIndex ? { ...g, options: [...g.options, { productId: '', active: true }] } : g,
      ),
    }));
  }

  protected removeOption(groupIndex: number, optionIndex: number): void {
    this.model.update((m) => ({
      ...m,
      groups: m.groups.map((g, i) =>
        i === groupIndex ? { ...g, options: g.options.filter((_, j) => j !== optionIndex) } : g,
      ),
    }));
    this.serverError.set('');
  }

  protected async save(): Promise<void> {
    this.serverError.set('');
    this.attempted.set(true);
    await submit(this.comboForm, async () => {
      this.saving.set(true);
      try {
        const m = this.model();
        const body = {
          components: m.components.map((c) => ({ productId: Number(c.productId), quantity: c.quantity })),
          groups: m.groups.map((g) => ({
            name: g.name.trim(),
            options: g.options.map((o) => ({ productId: Number(o.productId), active: o.active })),
          })),
        };
        this.#apply(await this.#combos.save(this.productId(), body));
        this.#toast.success(COMBO_SAVED);
        this.configured.emit(!this.isEmpty());
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.saving.set(false);
      }
    });
  }

  async #loadCandidates(): Promise<void> {
    const all: ProductOption[] = [];
    const states = new Map<number, ProductState>();
    let page = 0;
    let totalPages = 1;
    while (page < totalPages) {
      const result = await this.#products.list({ q: '', categoryId: null, sellable: true, page, size: PAGE_SIZE });
      for (const p of result.content) {
        if (p.state) states.set(p.id, p.state);
        if (isComboMemberCandidate(p, this.productId())) all.push({ id: p.id, name: p.name });
      }
      totalPages = result.totalPages;
      page += 1;
    }
    this.#states.set(states);
    this.candidates.set(all);
  }

  #apply(combo: Combo): void {
    const extra: ProductOption[] = [
      ...combo.components.map((c) => ({ id: c.productId, name: c.productName })),
      ...combo.groups.flatMap((g) => g.options.map((o) => ({ id: o.productId, name: o.productName }))),
    ];
    this.#extraOptions.set(extra);
    this.attempted.set(false);
    this.model.set({
      components: combo.components.map((c) => ({ productId: String(c.productId), quantity: c.quantity })),
      groups: combo.groups.map((g) => ({
        name: g.name,
        options: g.options.map((o) => ({ productId: String(o.productId), active: o.active })),
      })),
    });
  }

  /** 422 (negocio) y 400 con `detail` se muestran en el editor; nunca `alert()`. */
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
