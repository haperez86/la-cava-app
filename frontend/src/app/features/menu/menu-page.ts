import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, computed, inject, input, OnInit, output, signal } from '@angular/core';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { formatIsoDate } from '../../shared/dates/business-date';
import { Pagination } from '../../shared/pagination/pagination';
import { InventoryService } from '../inventory/inventory.service';
import { PortionFigures } from '../inventory/portion-figures';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { Icon } from '../../shared/icons/icon';
import { normalizeControlUnit } from './control-unit';
import { Category, Product, ProductStateFilter } from './product.model';
import { CategoryDialog } from './category-dialog';
import { ProductForm } from './product-form';
import { ProductsService } from './products.service';

export const MENU_PAGE_SIZE = 12;
/** Con el filtro de estado de inventario (que se aplica en el cliente) se trae una página amplia para no perder productos. */
export const INVENTORY_FILTER_PAGE_SIZE = 100;
const DEFAULT_ICON = '🍽';

/** Opciones del filtro de estado (CA2); `null` = Todos, no se envía. */
export const STATE_FILTERS: readonly { readonly value: ProductStateFilter | null; readonly label: string }[] = [
  { value: null, label: 'Todos' },
  { value: 'ON_MENU', label: 'En la carta' },
  { value: 'OUT_OF_STOCK', label: 'Agotados' },
  { value: 'SEASONAL', label: 'De temporada' },
  { value: 'OUT_OF_SEASON', label: 'Fuera de temporada' },
  { value: 'INACTIVE', label: 'Inactivos' },
];

/** Editor abierto: alta (`product` null) o edición. */
interface EditorState {
  readonly product: Product | null;
}

export type InventoryStockFilter = 'AVAILABLE' | 'LOW' | 'OUT';
interface InventoryProductStats {
  readonly registered: number;
  readonly available: number;
  readonly low: number;
  readonly out: number;
}
const EMPTY_INVENTORY_STATS: InventoryProductStats = { registered: 0, available: 0, low: 0, out: 0 };

/** "Menú y productos" (LCV-HU-02): listado con búsqueda, categoría y paginación; alta, edición y retiro. */
@Component({
  selector: 'app-menu-page',
  imports: [Icon, CopCurrencyPipe, Pagination, PortionFigures, ProductForm, CategoryDialog, CdkTrapFocus],
  templateUrl: './menu-page.html',
  styleUrl: './menu-page.scss',
  host: { '(document:keydown.escape)': 'closeEditor()' },
})
export class MenuPage implements OnInit {
  readonly #products = inject(ProductsService);
  readonly #inventory = inject(InventoryService);
  readonly #toast = inject(ToastService);

  readonly inventoryMode = input(false);
  readonly inventoryProductSelected = output<Product>();
  /** Filtro de existencias con el que abre la vista de inventario (p. ej. enlace del tablero). */
  readonly initialStockState = input<InventoryStockFilter | null>(null);
  /** "Movimiento" de una fila: el padre pregunta el tipo (entrada, salida o ajuste) y abre el formulario. */
  readonly inventoryMovementRequested = output<Product>();

  protected readonly pageSize = MENU_PAGE_SIZE;
  protected readonly defaultIcon = DEFAULT_ICON;
  protected readonly formatDate = formatIsoDate;

  protected readonly q = signal('');
  protected readonly categoryId = signal<number | null>(null);
  protected readonly state = signal<ProductStateFilter | null>(null);
  protected readonly stateFilters = STATE_FILTERS;
  protected readonly inventoryState = signal<InventoryStockFilter | null>(null);
  protected readonly page = signal(0);
  protected readonly items = signal<readonly Product[]>([]);
  protected readonly inventoryStats = signal<InventoryProductStats>(EMPTY_INVENTORY_STATS);
  protected readonly inventoryItems = computed(() => {
    const filter = this.inventoryState();
    if (!filter) return this.items();
    return this.items().filter((product) => this.stockState(product) === filter);
  });
  protected readonly totalElements = signal(0);
  protected readonly loading = signal(false);
  protected readonly categories = signal<readonly Category[]>([]);
  protected readonly editor = signal<EditorState | null>(null);
  protected readonly categoriesOpen = signal(false);
  protected readonly toggling = signal<number | null>(null);

  #requestId = 0;

  ngOnInit(): void {
    this.inventoryState.set(this.inventoryMode() ? this.initialStockState() : null);
    void this.load();
    void this.loadCategories();
    if (this.inventoryMode()) void this.loadInventoryStats();
  }

  protected onSearch(value: string): void {
    this.q.set(value);
    this.page.set(0);
    void this.load();
  }

  protected onCategory(value: string): void {
    this.categoryId.set(value ? Number(value) : null);
    this.page.set(0);
    void this.load();
  }

  protected onState(value: string): void {
    this.state.set((value || null) as ProductStateFilter | null);
    this.page.set(0);
    void this.load();
  }

  protected onInventoryState(value: string): void {
    this.inventoryState.set((value || null) as InventoryStockFilter | null);
    this.page.set(0);
    void this.load();
  }

  protected stockState(product: Product): InventoryStockFilter {
    if (product.available === 0) return 'OUT';
    // Sin mínimo configurado (0) nunca hay stock bajo; consistente con el backend.
    return product.minStock > 0 && product.available <= product.minStock ? 'LOW' : 'AVAILABLE';
  }

  /** Unidad de control tal como la muestra el selector (UNIDAD → Unidad); '—' si no hay. */
  protected unitOf(product: Product): string {
    return product.controlUnit?.trim() ? normalizeControlUnit(product.controlUnit) : '—';
  }

  protected stockStateLabel(product: Product): string {
    const state = this.stockState(product);
    return state === 'OUT' ? 'Agotado' : state === 'LOW' ? 'Stock bajo' : 'Disponible';
  }

  /** "copa(s)" bajo la existencia y el mínimo, como la demo; vacío si el producto no tiene unidad. */
  protected unitLabel(product: Product): string {
    return product.controlUnit?.trim() ? `${normalizeControlUnit(product.controlUnit).toLowerCase()}(s)` : '';
  }

  protected selectInventoryProduct(product: Product): void {
    this.inventoryProductSelected.emit(product);
  }

  protected requestMovement(product: Product): void {
    this.inventoryMovementRequested.emit(product);
  }

  /** Recarga la lista y las tarjetas tras un movimiento de existencias registrado fuera de este componente. */
  refresh(): void {
    void this.load();
    if (this.inventoryMode()) void this.loadInventoryStats();
  }

  protected onPage(page: number): void {
    this.page.set(page);
    void this.load();
  }

  /** Abre el formulario de alta (también desde el encabezado de Inventario). */
  openCreate(): void {
    this.editor.set({ product: null });
  }

  protected openEdit(product: Product): void {
    this.editor.set({ product });
  }

  protected closeEditor(): void {
    this.editor.set(null);
  }

  protected openCategories(): void {
    this.categoriesOpen.set(true);
  }

  protected closeCategories(): void {
    this.categoriesOpen.set(false);
  }

  /** Tras crear, renombrar o eliminar: refresca la lista del selector y los productos (el nombre viene del backend). */
  protected onCategoriesChanged(): void {
    void this.loadCategories().then(() => {
      // Si la categoría del filtro ya no existe, se vuelve a "Todas".
      const selected = this.categoryId();
      if (selected !== null && !this.categories().some((c) => c.id === selected)) {
        this.categoryId.set(null);
        this.page.set(0);
      }
      void this.load();
    });
  }

  protected onSaved(product: Product): void {
    const created = this.editor()?.product === null;
    this.editor.set(null);
    this.#toast.success(created ? `Producto «${product.name}» creado.` : `Producto «${product.name}» actualizado.`);
    void this.load();
    void this.loadCategories();
    if (this.inventoryMode()) void this.loadInventoryStats();
  }

  /** CA3: retirar de la carta o volver a ella. */
  protected async toggleActive(product: Product): Promise<void> {
    const active = !product.active;
    this.toggling.set(product.id);
    try {
      await this.#products.setActive(product.id, active);
      this.items.update((list) => list.map((p) => (p.id === product.id ? { ...p, active } : p)));
      void this.load(); // state, orderable y blockReason los calcula el backend
      if (this.inventoryMode()) void this.loadInventoryStats();
      this.#toast.success(
        active ? `«${product.name}» volvió a la carta.` : `«${product.name}» se retiró de la carta.`,
      );
    } catch (e) {
      this.#toast.error(problemMessage(e));
    } finally {
      this.toggling.set(null);
    }
  }

  protected async load(): Promise<void> {
    const requestId = ++this.#requestId;
    this.loading.set(true);
    try {
      const result = await this.#products.list({
        q: this.q(),
        categoryId: this.categoryId(),
        state: this.inventoryMode() ? null : this.state(),
        // Los insumos solo viven en Inventario; el Menú pide solo lo vendible.
        sellable: this.inventoryMode() ? null : true,
        // Inventario solo ve productos que controlan existencias (los combos se venden sin lotes).
        tracksStock: this.inventoryMode() ? true : null,
        page: this.page(),
        size: this.inventoryMode() && this.inventoryState() ? INVENTORY_FILTER_PAGE_SIZE : MENU_PAGE_SIZE,
      });
      if (requestId === this.#requestId) {
        this.items.set(result.content);
        this.totalElements.set(result.totalElements);
      }
    } catch (e) {
      if (requestId === this.#requestId) {
        this.#toast.error(problemMessage(e));
      }
    } finally {
      if (requestId === this.#requestId) {
        this.loading.set(false);
      }
    }
  }

  protected async loadInventoryStats(): Promise<void> {
    try {
      const base = { q: '', categoryId: null, tracksStock: true, page: 0, size: 1 } as const;
      const [all, inactive, summary] = await Promise.all([
        this.#products.list({ ...base, state: null }),
        this.#products.list({ ...base, state: 'INACTIVE' }),
        this.#inventory.summary(),
      ]);
      const registered = Math.max(0, all.totalElements - inactive.totalElements);
      const low = summary.lowStock;
      const out = summary.outOfStock;
      this.inventoryStats.set({ registered, low, out, available: Math.max(0, registered - low - out) });
    } catch (error) {
      this.#toast.error(problemMessage(error));
    }
  }

  protected async loadCategories(): Promise<void> {
    try {
      this.categories.set(await this.#products.categories());
    } catch {
      // Sin categorías la pantalla sigue siendo usable: el filtro queda en "Todas" y se pueden escribir.
    }
  }
}
