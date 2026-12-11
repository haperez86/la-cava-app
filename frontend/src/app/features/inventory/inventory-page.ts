import { Component, computed, ElementRef, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { businessToday } from '../../shared/dates/business-date';
import { downloadBlob } from '../../shared/files/download-file';
import { CategoryDialog } from '../menu/category-dialog';
import { InventoryStockFilter, MenuPage } from '../menu/menu-page';
import { Category, Product } from '../menu/product.model';
import { ReportsService } from '../reports/reports.service';
import { ConfirmDialog } from './confirm-dialog';
import { InventoryRow, Lot, OutputResult, WriteOffResult } from './inventory.model';
import { InventoryService } from './inventory.service';
import { InventoryAdjustmentForm } from './inventory-adjustment-form';
import { LotDetail } from './lot-detail';
import { LotInForm } from './lot-in-form';
import { LotOutForm } from './lot-out-form';
import { MovementHistory } from './movement-history';
import { OutputTypeDialog } from './output-type-dialog';
import { ProductMovementDialog, ProductMovementKind } from './product-movement-dialog';
import { CdkTrapFocus } from '@angular/cdk/a11y';

export const WRITE_OFF_CONFIRM = 'Se dejarán en 0 todos los lotes vencidos. ¿Continuar?';
export const CSV_ERROR = 'No se pudo exportar el CSV.';
export const NO_EXPIRED_LOTS = 'No hay lotes vencidos.';

/** Mensaje de éxito de una entrada (LCV-HU-04 CA1). */
export function lotRegisteredMessage(lot: Lot): string {
  return `Lote registrado: ${lot.quantityReceived} × ${lot.productName}`;
}

/** Mensaje de éxito de una salida (LCV-HU-05 CA1/CA2): menciona el reparto si tocó varios lotes. */
export function outputRegisteredMessage(result: OutputResult): string {
  const lots = result.consumed.length;
  const split = lots > 1 ? ` (de ${lots} lotes)` : '';
  return `Salida registrada: ${result.quantity} × ${result.productName}${split}`;
}

/** Mensaje de la baja de vencidos (LCV-HU-05 CA3). */
export function writeOffMessage(result: WriteOffResult): string {
  return result.lots === 0
    ? NO_EXPIRED_LOTS
    : `Se dieron de baja ${result.lots} lote(s), ${result.units} unidad(es).`;
}

/** Filtro de existencias válido de `?state=` (enlaces del tablero) o null; los estados de vencimiento no aplican a productos. */
export function initialStockState(value: string | null): InventoryStockFilter | null {
  return value === 'OUT' || value === 'LOW' || value === 'AVAILABLE' ? value : null;
}

/** Vistas de la pantalla, como las pestañas de la demo. */
export type InventoryView = 'products' | 'categories' | 'history';

/** Encabezado único de cada vista (título y subtítulo de la demo). */
export const INVENTORY_HEADS: Readonly<Record<InventoryView, { readonly title: string; readonly subtitle: string }>> = {
  products: { title: 'Inventario', subtitle: 'Administra tus productos y controla las existencias de La Cava.' },
  categories: { title: 'Categorías', subtitle: 'Organiza y administra las categorías de los productos de La Cava.' },
  history: {
    title: 'Movimientos',
    subtitle: 'Registra entradas, salidas y ajustes; consulta la trazabilidad completa de cada cambio de existencia.',
  },
};

type OpenDialog = 'none' | 'chooser' | 'entry' | 'output' | 'adjustment' | 'writeOff' | 'types';

/** Fila mínima para el detalle de lotes a partir de un producto del catálogo. */
function rowOfProduct(product: Product): InventoryRow {
  return {
    productId: product.id,
    name: product.name,
    icon: product.icon,
    categoryId: product.categoryId,
    categoryName: product.categoryName,
    seasonName: product.seasonName,
    seasonUntil: product.seasonUntil,
    available: product.available,
    minStock: product.minStock,
    nextExpiresOn: null,
    daysToExpiry: null,
    expiredUnits: 0,
    state: 'AVAILABLE',
    hasExpired: false,
    active: product.active,
    portionKind: product.portionKind ?? null,
    portionsPerPresentation: product.portionsPerPresentation ?? null,
  };
}

/**
 * "Inventario" (D32, D34, D70–D73): Productos (catálogo con existencias, por defecto), Categorías y Movimientos
 * (historial). Las entradas, salidas FEFO, ajustes por conteo, baja de vencidos, tipos de salida, CSV y el
 * detalle de lotes siguen disponibles como acciones secundarias.
 */
@Component({
  selector: 'app-inventory-page',
  imports: [
    MenuPage,
    CategoryDialog,
    LotInForm,
    LotOutForm,
    InventoryAdjustmentForm,
    MovementHistory,
    OutputTypeDialog,
    ProductMovementDialog,
    ConfirmDialog,
    LotDetail,
    CdkTrapFocus,
  ],
  templateUrl: './inventory-page.html',
  styleUrl: './inventory-page.scss',
  host: { '(document:keydown.escape)': 'closeForm()' },
})
export class InventoryPage {
  readonly #inventory = inject(InventoryService);
  readonly #reports = inject(ReportsService);
  readonly #toast = inject(ToastService);
  readonly #route = inject(ActivatedRoute);
  readonly #host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly writeOffConfirm = WRITE_OFF_CONFIRM;
  protected readonly view = signal<InventoryView>('products');
  protected readonly head = computed(() => INVENTORY_HEADS[this.view()]);
  protected readonly open = signal<OpenDialog>('none');
  protected readonly writingOff = signal(false);
  protected readonly exportingCsv = signal(false);
  /** Se incrementa tras cada cambio de existencias; cada incremento recarga las tarjetas y la lista. */
  readonly reloadTick = signal(0);

  /** Filtro de existencias inicial desde `?state=` (D48); un valor desconocido se ignora. */
  protected readonly initialStock = initialStockState(this.#route.snapshot.queryParamMap.get('state'));
  protected readonly categories = signal<readonly Category[]>([]);
  /** Producto de la fila "Movimiento" y producto que llega preseleccionado al formulario. */
  protected readonly movementProduct = signal<Product | null>(null);
  protected readonly preselectedProductId = signal<number | null>(null);
  /** Producto con el detalle de lotes y movimientos abierto (CA4). */
  protected readonly detail = signal<InventoryRow | null>(null);

  private readonly catalog = viewChild(MenuPage);
  private readonly detailView = viewChild(LotDetail);

  /** Recarga tarjetas, lista y el detalle abierto tras una entrada, salida, ajuste o baja. */
  reload(): void {
    this.reloadTick.update((n) => n + 1);
    this.catalog()?.refresh();
    this.detailView()?.refresh();
  }

  protected showView(view: InventoryView): void {
    this.view.set(view);
    this.detail.set(null);
    if (view === 'categories') {
      void this.loadCategories();
    }
  }

  protected openDetail(product: Product): void {
    this.detail.set(rowOfProduct(product));
  }

  protected closeDetail(): void {
    this.detail.set(null);
  }

  protected askMovement(product: Product): void {
    this.movementProduct.set(product);
    this.open.set('chooser');
  }

  protected chooseMovement(kind: ProductMovementKind): void {
    this.preselectedProductId.set(this.movementProduct()?.id ?? null);
    this.open.set(kind);
  }

  /** «＋ Registrar movimiento»: el mismo selector de tipo, sin producto preseleccionado. */
  protected openMovement(): void {
    this.movementProduct.set(null);
    this.open.set('chooser');
  }

  /** «＋ Nuevo producto» del encabezado: abre el formulario del catálogo. */
  protected newProduct(): void {
    this.catalog()?.openCreate();
  }

  /** «＋ Nueva categoría»: enfoca el formulario en línea de la vista de categorías. */
  protected newCategory(): void {
    this.#host.nativeElement.querySelector<HTMLInputElement>('#cat-new')?.focus();
  }

  protected openTypes(): void {
    this.open.set('types');
  }

  protected closeDialog(): void {
    this.open.set('none');
  }

  /** HU-26 CA1: CSV de los movimientos del mes en curso (el rango libre se elige en Informes). */
  protected async exportMovements(): Promise<void> {
    this.exportingCsv.set(true);
    try {
      const { blob, filename } = await this.#reports.csv('movements', {
        month: businessToday().slice(0, 7),
        from: '',
        to: '',
      });
      downloadBlob(blob, filename);
    } catch (e) {
      this.#toast.error(problemMessage(e, CSV_ERROR));
    } finally {
      this.exportingCsv.set(false);
    }
  }

  protected askWriteOff(): void {
    this.open.set('writeOff');
  }

  /**
   * Escape: cierra el formulario abierto o, si no hay ninguno, el detalle.
   * Las confirmaciones y el selector de movimiento manejan su propio Escape.
   */
  protected closeForm(): void {
    if (this.open() === 'entry' || this.open() === 'output' || this.open() === 'adjustment') {
      this.open.set('none');
    } else if (this.open() === 'none') {
      this.detail.set(null);
    }
  }

  protected cancelWriteOff(): void {
    this.open.set('none');
  }

  protected onSaved(lot: Lot): void {
    this.open.set('none');
    this.#toast.success(lotRegisteredMessage(lot));
    this.reload();
  }

  protected onOutputSaved(result: OutputResult): void {
    this.open.set('none');
    this.#toast.success(outputRegisteredMessage(result));
    this.reload();
  }

  protected onAdjustmentSaved(): void {
    this.open.set('none');
    this.#toast.success('Ajuste registrado.');
    this.reload();
  }

  protected async confirmWriteOff(): Promise<void> {
    this.writingOff.set(true);
    try {
      const result = await this.#inventory.writeOffExpired();
      this.open.set('none');
      if (result.lots === 0) {
        this.#toast.info(writeOffMessage(result));
      } else {
        this.#toast.success(writeOffMessage(result));
        this.reload();
      }
    } catch (e) {
      this.open.set('none');
      this.#toast.error(problemMessage(e));
    } finally {
      this.writingOff.set(false);
    }
  }

  protected async loadCategories(): Promise<void> {
    try {
      this.categories.set(await this.#inventory.categories());
    } catch (e) {
      this.#toast.error(problemMessage(e));
    }
  }
}
