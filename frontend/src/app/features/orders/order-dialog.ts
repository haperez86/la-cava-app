import { CdkTrapFocus } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import {
  FieldTree,
  FormField,
  ValidationError,
  applyEach,
  form,
  maxLength,
  required,
  submit,
} from '@angular/forms/signals';
import { ProblemDetail, problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { BlockReason, Category, Product } from '../menu/product.model';
import { ProductsService } from '../menu/products.service';
import { CustomerTab } from '../tables/tables.model';
import { ticketText } from '../tables/open-tab-dialog';
import { TablesService } from '../tables/tables.service';
import { ComboOptions, CreateOrderItem, CreateOrderRequest, Order, Waiter } from './order.model';
import { IdempotencyKeys } from './idempotency-key';
import { OrdersService } from './orders.service';

/** Observación por ítem (especificación §3.1). */
export const ITEM_NOTE_MAX_LENGTH = 80;
/** Observación general del pedido (especificación §3.1). */
export const ORDER_NOTE_MAX_LENGTH = 140;
export const TABLE_REQUIRED = 'Elige la cuenta.';
export const WAITER_REQUIRED = 'Elige el mesero que atiende.';
/** Mismo texto del 403 del backend cuando el comprobante de la mesa no sirve (D37). */
export const RESCAN_TABLE = 'Escanea de nuevo el QR de la mesa.';
export const NO_PRODUCTS_MATCH = 'No hay productos que coincidan con el filtro.';
/**
 * Productos que pide la lista del pedido: una sola página de 100, ordenada por nombre.
 * Pendiente documentado: si la carta supera 100 productos, los demás no aparecen; habrá que paginar o subir el tope.
 */
export const ORDER_PRODUCTS_PAGE_SIZE = 100;

export function orderSent(id: number): string {
  return `Pedido #${id} enviado.`;
}

export function onlyAvailable(available: number): string {
  return `Solo hay ${available} disponible(s).`;
}

export function notOrderable(reason: string): string {
  return `No disponible: ${reason}.`;
}

/** Quién crea el pedido: el mesero (mesa del QR y comprobante, D37) o el personal de caja/administración. */
export type OrderDialogMode = 'waiter' | 'staff';

export function unitsLabel(units: number): string {
  if (!units) {
    return 'Sin productos';
  }
  return units === 1 ? '1 unidad' : `${units} unidades`;
}

/** Mesa fija del pedido (la del QR del mesero). */
export interface OrderTable {
  readonly id: number;
  readonly number: number;
  /** Cuenta de cliente (HU-37): "Nombre · Ticket N" en lugar de "Mesa N". */
  readonly label?: string;
}

/** Opción elegida para un grupo de un combo (P7); `groupName`/`productName` solo se usan para mostrar la línea. */
interface LineSelection {
  groupId: number;
  groupName: string;
  productId: number;
  productName: string;
}

/** Una línea del pedido se identifica por producto + selecciones: otra selección del mismo combo es otra línea. */
interface OrderLine {
  productId: number;
  quantity: number;
  note: string;
  selections: LineSelection[];
}

/** Clave de una línea: producto y selecciones ordenadas por grupo (vacías = línea sin selección). */
export function lineKey(productId: number, selections: readonly { groupId: number; productId: number }[]): string {
  return `${productId}:${[...selections]
    .sort((a, b) => a.groupId - b.groupId)
    .map((s) => `${s.groupId}-${s.productId}`)
    .join(',')}`;
}

/** Texto de las selecciones de una línea: «Cerveza: Club Colombia · Tapa: Nachos». */
export function selectionsText(selections: readonly { groupName: string; productName: string }[]): string {
  return selections.map((s) => `${s.groupName}: ${s.productName}`).join(' · ');
}

/** Combo con grupos abierto en el selector: opciones y elección parcial. */
interface ComboPicker {
  readonly product: Product;
  readonly options: ComboOptions;
}

interface OrderModel {
  /** Id de la mesa como texto (valor del select); vacío = sin elegir. */
  tableId: string;
  /** Id del mesero como texto (valor del select); vacío = sin elegir. */
  waiterId: string;
  note: string;
  items: OrderLine[];
}

/** 422 del backend: el detail nombra el producto y lo disponible (D38). */
interface StockProblem extends ProblemDetail {
  readonly productId?: number;
  readonly available?: number;
  /** Motivo cuando el producto no se puede pedir (retirado, fuera de temporada). */
  readonly reason?: string;
}

/** Texto sin tildes y en minúsculas para buscar. */
function fold(text: string): string {
  return text.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().trim();
}

/**
 * Modal "Nuevo pedido" (LCV-HU-10). Búsqueda y pestañas de categoría que filtran, lista compacta con −/+ y barra
 * inferior fija con unidades, total y "Enviar pedido" (CA1); productos no disponibles deshabilitados con su
 * motivo y sin superar la existencia vigente (CA2); observaciones por ítem y general (CA3).
 * Con `table` y `tableCode` (mesero, D37) la mesa queda fija y el mesero es quien pide; sin ellos (cajero o
 * administrador) se eligen mesa y mesero (CA4).
 */
@Component({
  selector: 'app-order-dialog',
  imports: [CdkTrapFocus, CopCurrencyPipe, FormField],
  templateUrl: './order-dialog.html',
  styleUrl: './order-dialog.scss',
  host: { '(document:keydown.escape)': 'close()' },
  // Escape, la × y el fondo no cierran mientras se envía (close() lo ignora).
})
export class OrderDialog implements OnInit {
  readonly #orders = inject(OrdersService);
  readonly #products = inject(ProductsService);
  readonly #tables = inject(TablesService);
  readonly #keys = new IdempotencyKeys();
  readonly #toast = inject(ToastService);
  readonly #host = inject<ElementRef<HTMLElement>>(ElementRef);
  readonly #injector = inject(Injector);

  /** `waiter`: el mesero es quien pide y envía `tableCode`; `staff`: se elige el mesero (CA4). */
  readonly mode = input<OrderDialogMode>('staff');
  /** Mesa fija; `null` = se elige en el formulario. */
  readonly table = input<OrderTable | null>(null);
  /** Comprobante `tablePass` de la mesa (modo `waiter`). */
  readonly tableCode = input('');
  /** Cuenta de cliente (HU-37, D61): el mesero no envía `tableCode` porque no hay QR. */
  readonly passless = input(false);
  /** Nombre de quien atiende, para el encabezado del mesero. */
  readonly waiterName = input('');

  readonly created = output<Order>();
  readonly closed = output<void>();
  /** 403: el comprobante venció o ya no sirve; el mesero debe volver a escanear. */
  readonly passRejected = output<void>();

  protected readonly noProducts = NO_PRODUCTS_MATCH;
  protected readonly picksTable = computed(() => this.table() === null);
  protected readonly picksWaiter = computed(() => this.mode() === 'staff');
  protected readonly eyebrow = computed(() => {
    const table = this.table();
    if (!table) {
      return 'Servicio en mesa';
    }
    const name = table.label ?? `Mesa ${table.number}`;
    return this.waiterName() ? `${name} · ${this.waiterName()}` : name;
  });

  protected readonly products = signal<readonly Product[]>([]);
  protected readonly categories = signal<readonly Category[]>([]);
  /** HU-38 (D65): cuentas de cliente abiertas que el staff puede elegir ("Nombre · Ticket N"). */
  protected readonly tabs = signal<readonly CustomerTab[]>([]);
  protected readonly tabLabel = (tab: CustomerTab): string => `${tab.customerName} · ${ticketText(tab.ticketNumber)}`;
  protected readonly waiters = signal<readonly Waiter[]>([]);
  protected readonly loading = signal(true);
  protected readonly submitting = signal(false);
  protected readonly search = signal('');
  /** Pestaña de categoría; `null` = "Todas". */
  protected readonly categoryId = signal<number | null>(null);
  /** Líneas (por `lineKey`) con la observación abierta. */
  protected readonly openNotes = signal<ReadonlySet<string>>(new Set());
  /** P7: combo con grupos cuyo selector está abierto (uno a la vez). */
  protected readonly picker = signal<ComboPicker | null>(null);
  /** P7: opción elegida por grupo (groupId → productId) en el selector abierto. */
  protected readonly chosen = signal<ReadonlyMap<number, number>>(new Map());
  /** Producto cuyas opciones se están consultando. */
  protected readonly loadingOptions = signal<number | null>(null);
  /** Error al consultar las opciones de un combo (productId → mensaje), visible en su fila. */
  protected readonly optionsError = signal<{ productId: number; message: string } | null>(null);
  readonly #comboCache = new Map<number, ComboOptions>();
  /** CA5: productos que no alcanzaron (422) con el mensaje a mostrar en su fila. */
  protected readonly conflicts = signal<ReadonlyMap<number, string>>(new Map());

  protected readonly model = signal<OrderModel>({ tableId: '', waiterId: '', note: '', items: [] });
  protected readonly orderForm = form(this.model, (p) => {
    required(p.tableId, { message: TABLE_REQUIRED, when: () => this.picksTable() });
    required(p.waiterId, { message: WAITER_REQUIRED, when: () => this.picksWaiter() });
    maxLength(p.note, ORDER_NOTE_MAX_LENGTH, { message: `Máximo ${ORDER_NOTE_MAX_LENGTH} caracteres.` });
    applyEach(p.items, (item) => {
      maxLength(item.note, ITEM_NOTE_MAX_LENGTH, { message: `Máximo ${ITEM_NOTE_MAX_LENGTH} caracteres.` });
    });
  });

  /** Cantidad pedida por producto (suma de sus líneas). */
  protected readonly quantities = computed(() => {
    const totals = new Map<number, number>();
    for (const line of this.model().items) {
      totals.set(line.productId, (totals.get(line.productId) ?? 0) + line.quantity);
    }
    return totals;
  });
  /** Líneas con selecciones de cada producto, con su posición en el formulario. */
  protected readonly selectionLines = computed(() => {
    const byProduct = new Map<number, { line: OrderLine; index: number; key: string }[]>();
    this.model().items.forEach((line, index) => {
      if (line.selections.length) {
        const list = byProduct.get(line.productId) ?? [];
        list.push({ line, index, key: lineKey(line.productId, line.selections) });
        byProduct.set(line.productId, list);
      }
    });
    return byProduct;
  });
  /** El selector puede confirmarse cuando hay una opción elegida por cada grupo. */
  protected readonly pickerComplete = computed(() => {
    const picker = this.picker();
    return !!picker && picker.options.groups.every((g) => this.chosen().has(g.id));
  });
  readonly #productById = computed(() => new Map(this.products().map((p) => [p.id, p] as const)));

  /** CA1: la búsqueda (nombre, descripción o categoría) y la pestaña filtran; los no disponibles van al final. */
  protected readonly visibleProducts = computed(() => {
    const q = fold(this.search());
    const categoryId = this.categoryId();
    return this.products()
      .filter((p) => categoryId === null || p.categoryId === categoryId)
      .filter((p) => !q || fold(`${p.name} ${p.description ?? ''} ${p.categoryName}`).includes(q))
      .sort((a, b) => Number(!a.orderable) - Number(!b.orderable));
  });

  protected readonly units = computed(() => this.model().items.reduce((sum, line) => sum + line.quantity, 0));
  protected readonly total = computed(() => {
    const byId = this.#productById();
    return this.model().items.reduce((sum, line) => sum + line.quantity * Number(byId.get(line.productId)?.price ?? 0), 0);
  });
  protected readonly unitsText = computed(() => unitsLabel(this.units()));
  /** Alguna línea pide más de lo disponible o un producto que ya no se puede pedir: no se puede enviar. */
  protected readonly exceedsStock = computed(() => {
    const byId = this.#productById();
    return [...this.quantities()].some(([productId, quantity]) => {
      const product = byId.get(productId);
      return !product || !product.orderable || (product.tracksStock !== false && quantity > product.available);
    });
  });

  #destroyed = false;

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.#destroyed = true));
  }

  ngOnInit(): void {
    void this.#load();
  }

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.closed.emit();
  }

  protected qtyOf(productId: number): number {
    return this.quantities().get(productId) ?? 0;
  }

  /** CA2: solo productos pedibles y sin superar la existencia vigente. */
  protected canAdd(product: Product): boolean {
    // Los productos no controlados (combos) no tienen tope por existencia.
    return product.orderable && (product.tracksStock === false || this.qtyOf(product.id) < product.available);
  }

  /** Cantidad de la línea sin selecciones del producto (la que mueven el − y el + de su fila). */
  protected plainQtyOf(productId: number): number {
    return this.model().items.find((l) => l.productId === productId && !l.selections.length)?.quantity ?? 0;
  }

  /** Clave de la línea sin selecciones de un producto (para su nota). */
  protected plainKey(productId: number): string {
    return lineKey(productId, []);
  }

  /**
   * "+" de la fila. Un combo configurado consulta sus opciones (una vez por combo): con grupos abre el selector,
   * sin grupos (solo componentes fijos) se agrega igual que cualquier producto.
   */
  protected async increment(product: Product): Promise<void> {
    if (!this.canAdd(product) || this.loadingOptions() !== null) {
      return;
    }
    if (product.comboConfigured) {
      this.optionsError.set(null);
      const options = await this.#optionsOf(product);
      if (this.#destroyed) {
        return;
      }
      if (!options) {
        this.#scrollToSoon('[data-testid="options-error"]');
        return;
      }
      if (options.groups.length) {
        this.chosen.set(new Map());
        this.picker.set({ product, options });
        // El selector se abre bajo la tarjeta: en pantallas bajas queda fuera de vista, así que se lleva a la vista.
        this.#scrollToSoon('.combo-picker');
        return;
      }
    }
    this.#addLine(product, []);
  }

  protected decrement(product: Product): void {
    this.#changeLine(product.id, [], -1);
  }

  /** "+" de una línea con selecciones: mismo combo y misma selección acumulan cantidad. */
  protected incrementLine(line: OrderLine): void {
    const product = this.#productById().get(line.productId);
    if (product && this.canAdd(product)) {
      this.#addLine(product, line.selections);
    }
  }

  protected decrementLine(line: OrderLine): void {
    this.#changeLine(line.productId, line.selections, -1);
  }

  protected canAddLine(line: OrderLine): boolean {
    const product = this.#productById().get(line.productId);
    return !!product && this.canAdd(product);
  }

  protected selectionsText = selectionsText;

  protected choose(groupId: number, productId: number): void {
    this.chosen.update((map) => new Map(map).set(groupId, productId));
  }

  protected cancelPicker(): void {
    this.picker.set(null);
    this.chosen.set(new Map());
  }

  /** Confirma el selector: agrega (o acumula) la línea del combo con la selección elegida. */
  protected confirmPicker(): void {
    const picker = this.picker();
    if (!picker || !this.pickerComplete()) {
      return;
    }
    const selections: LineSelection[] = picker.options.groups.map((group) => {
      const productId = this.chosen().get(group.id)!;
      const option = group.options.find((o) => o.productId === productId)!;
      return { groupId: group.id, groupName: group.name, productId, productName: option.name };
    });
    if (this.canAdd(picker.product)) {
      this.#addLine(picker.product, selections);
    }
    this.cancelPicker();
  }

  /** CA3: la observación de la línea se abre al tocar "Nota". */
  protected toggleNote(key: string): void {
    this.openNotes.update((set) => {
      const next = new Set(set);
      if (!next.delete(key)) {
        next.add(key);
      }
      return next;
    });
  }

  /** Campo de la observación de una línea del formulario. */
  protected noteFieldAt(index: number): FieldTree<string> | undefined {
    return index >= 0 && index < this.model().items.length ? this.orderForm.items[index].note : undefined;
  }

  /** Campo de la observación de la línea sin selecciones del producto, si está en el pedido. */
  protected noteField(productId: number): FieldTree<string> | undefined {
    const index = this.model().items.findIndex((line) => line.productId === productId && !line.selections.length);
    return this.noteFieldAt(index);
  }

  async #optionsOf(product: Product): Promise<ComboOptions | null> {
    const cached = this.#comboCache.get(product.id);
    if (cached) {
      return cached;
    }
    this.loadingOptions.set(product.id);
    try {
      const options = await this.#orders.comboOptions(product.id);
      this.#comboCache.set(product.id, options);
      return options;
    } catch (e) {
      const message = problemMessage(e);
      this.optionsError.set({ productId: product.id, message });
      this.#toast.error(message);
      return null;
    } finally {
      this.loadingOptions.set(null);
    }
  }

  /** Tras el próximo render lleva a la vista el elemento (selector o error de opciones); sin animación si el usuario la reduce. */
  #scrollToSoon(selector: string): void {
    afterNextRender(
      () => {
        const target = this.#host.nativeElement.querySelector(selector);
        const reduce = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
        target?.scrollIntoView?.({ block: 'center', behavior: reduce ? 'auto' : 'smooth' });
      },
      { injector: this.#injector },
    );
  }

  #addLine(product: Product, selections: readonly LineSelection[]): void {
    this.#clearConflict(product.id);
    const key = lineKey(product.id, selections);
    this.model.update((m) => {
      const exists = m.items.some((line) => lineKey(line.productId, line.selections) === key);
      const items = exists
        ? m.items.map((line) =>
            lineKey(line.productId, line.selections) === key ? { ...line, quantity: line.quantity + 1 } : line,
          )
        : [
            ...m.items,
            {
              productId: product.id,
              quantity: 1,
              note: '',
              selections: [...selections].sort((a, b) => a.groupId - b.groupId),
            },
          ];
      return { ...m, items };
    });
  }

  #changeLine(productId: number, selections: readonly LineSelection[], delta: number): void {
    const key = lineKey(productId, selections);
    const current = this.model().items.find((l) => lineKey(l.productId, l.selections) === key);
    if (!current || current.quantity + delta < 0) {
      return;
    }
    this.#clearConflict(productId);
    this.model.update((m) => ({
      ...m,
      items: m.items
        .map((line) => (lineKey(line.productId, line.selections) === key ? { ...line, quantity: line.quantity + delta } : line))
        .filter((line) => line.quantity > 0),
    }));
    this.#pruneNotes();
  }

  /** Cierra las notas abiertas de líneas que ya no existen. */
  #pruneNotes(): void {
    const keys = new Set(this.model().items.map((l) => lineKey(l.productId, l.selections)));
    this.openNotes.update((set) => new Set([...set].filter((k) => keys.has(k))));
  }

  protected setSearch(value: string): void {
    this.search.set(value);
  }

  protected setCategory(categoryId: number | null): void {
    this.categoryId.set(categoryId);
  }

  /** Primer error visible de un campo (tras tocarlo o al intentar enviar). */
  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected async onSubmit(): Promise<void> {
    if (!this.units() || this.submitting() || this.exceedsStock()) {
      return;
    }
    await submit(this.orderForm, async () => {
      this.submitting.set(true);
      try {
        const body = this.#body();
        const order = await this.#orders.create(body, this.#keys.keyFor(body));
        this.#keys.reset();
        this.#toast.success(orderSent(order.id));
        if (!this.#destroyed) {
          this.created.emit(order);
        }
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  #body(): CreateOrderRequest {
    const m = this.model();
    const table = this.table();
    const items: CreateOrderItem[] = m.items
      .filter((line) => line.quantity > 0)
      .map((line) => {
        const note = line.note.trim();
        return {
          productId: line.productId,
          quantity: line.quantity,
          ...(note ? { note } : {}),
          ...(line.selections.length
            ? { selections: line.selections.map((s) => ({ groupId: s.groupId, productId: s.productId })) }
            : {}),
        };
      });
    const note = m.note.trim();
    return {
      tableId: table ? table.id : Number(m.tableId),
      // Cuenta de cliente (HU-35): el mesero no envía pase QR.
      ...(this.picksWaiter() ? { waiterId: Number(m.waiterId) } : this.passless() ? {} : { tableCode: this.tableCode() }),
      items,
      ...(note ? { note } : {}),
    };
  }

  /** 422 → marca el producto y conserva el pedido; 403 del comprobante → volver a escanear; 400 → errores. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    const problem = problemOf(error) as StockProblem | null;
    if (status === 422) {
      this.#toast.error(problemMessage(error));
      this.#markConflict(problem);
      return undefined;
    }
    if (status === 403 && this.mode() === 'waiter') {
      this.#toast.error(problemMessage(error, RESCAN_TABLE));
      if (!this.#destroyed) {
        this.passRejected.emit();
      }
      return undefined;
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

  /**
   * El producto queda marcado con su mensaje; si no se puede pedir (`reason`) queda deshabilitado con ese motivo, y
   * su cantidad en el pedido baja a lo disponible (o sale si no queda nada), para no reenviar el mismo pedido.
   * El resto del pedido sigue igual.
   */
  #markConflict(problem: StockProblem | null): void {
    const productId = problem?.productId;
    if (typeof productId !== 'number') {
      return;
    }
    const available = typeof problem?.available === 'number' ? problem.available : 0;
    const reason = typeof problem?.reason === 'string' && problem.reason.trim() ? problem.reason.trim() : '';
    this.products.update((list) =>
      list.map((p) => {
        if (p.id !== productId) {
          return p;
        }
        if (reason) {
          return { ...p, available, orderable: false, blockReason: reason as BlockReason };
        }
        return {
          ...p,
          available,
          orderable: p.orderable && available > 0,
          blockReason: available > 0 ? p.blockReason : (p.blockReason ?? 'Agotado'),
        };
      }),
    );
    const limit = reason ? 0 : available;
    let remaining = limit;
    this.model.update((m) => ({
      ...m,
      items: m.items
        .map((line) => {
          if (line.productId !== productId) {
            return line;
          }
          const quantity = Math.min(line.quantity, remaining);
          remaining -= quantity;
          return { ...line, quantity };
        })
        .filter((line) => line.quantity > 0),
    }));
    this.#pruneNotes();
    this.conflicts.update((map) => new Map(map).set(productId, reason ? notOrderable(reason) : onlyAvailable(available)));
  }

  #clearConflict(productId: number): void {
    if (this.conflicts().has(productId)) {
      this.conflicts.update((map) => {
        const next = new Map(map);
        next.delete(productId);
        return next;
      });
    }
  }

  #fieldFor(apiField: string): FieldTree<unknown> | null {
    const f = this.orderForm;
    const fields: Record<string, FieldTree<unknown>> = {
      tableId: f.tableId,
      waiterId: f.waiterId,
      note: f.note,
    };
    const item = /^items\[(\d+)]\.note$/.exec(apiField);
    if (item) {
      const index = Number(item[1]);
      return index < this.model().items.length ? f.items[index].note : null;
    }
    return fields[apiField] ?? null;
  }

  async #load(): Promise<void> {
    try {
      const [page, categories, tables, waiters] = await Promise.all([
        this.#products.list({ q: '', categoryId: null, sellable: true, page: 0, size: ORDER_PRODUCTS_PAGE_SIZE }),
        this.#products.categories(),
        this.picksTable() ? this.#tables.tabs() : Promise.resolve([]),
        this.picksWaiter() ? this.#orders.waiters() : Promise.resolve([]),
      ]);
      this.products.set(page.content);
      this.categories.set(categories);
      this.tabs.set([...tables].sort((a, b) => a.ticketNumber - b.ticketNumber));
      this.waiters.set(waiters);
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.loading.set(false);
    }
  }
}
