import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormField, form, required, validate } from '@angular/forms/signals';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { HtmlPrinter, PRINT_ERROR } from '../../core/print/print-html';
import { businessToday, formatBusinessDateTime, formatIsoDate } from '../../shared/dates/business-date';
import { downloadBlob } from '../../shared/files/download-file';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { billHtml } from '../billing/bill-ticket';
import { paymentMethodLabel } from '../billing/payment-method';
import { BillingService } from '../billing/billing.service';
import { MonthlyReport, ReportQuery } from './report.model';
import { CsvKind, ReportsService } from './reports.service';

export const REPORT_ERROR = 'No se pudo cargar el informe.';
export const EXPORT_ERROR = 'No se pudo exportar el Excel.';
export const CSV_ERROR = 'No se pudo exportar el CSV.';
export const MONTH_REQUIRED = 'Elige el mes del informe.';
export const RANGE_INCOMPLETE = 'Indica la fecha inicial y la final del rango.';
export const RANGE_ORDER = 'La fecha inicial no puede ser posterior a la final.';
export const RANGE_TOO_LONG = 'El rango admite máximo 366 días.';
export const NO_TOP = 'No hay ventas en este periodo.';
export const NO_BILLS = 'No hay cuentas facturadas en este periodo.';
const MAX_RANGE_DAYS = 366;
const DAY_MS = 86_400_000;

interface FilterModel {
  /** 'AAAA-MM' (valor del input month). */
  month: string;
  /** 'AAAA-MM-DD'; vacío si no hay rango. */
  from: string;
  to: string;
}

const MONTH_NAMES = [
  'enero',
  'febrero',
  'marzo',
  'abril',
  'mayo',
  'junio',
  'julio',
  'agosto',
  'septiembre',
  'octubre',
  'noviembre',
  'diciembre',
];

/** 'AAAA-MM' → 'noviembre de 2026'; el texto tal cual si no tiene ese formato. */
export function monthLabel(month: string): string {
  const match = /^(\d{4})-(\d{2})$/.exec(month);
  const name = match ? MONTH_NAMES[Number(match[2]) - 1] : undefined;
  return match && name ? `${name} de ${match[1]}` : month;
}

/** Días inclusivos entre dos fechas 'AAAA-MM-DD' (calendario, sin zona horaria). */
function inclusiveDays(from: string, to: string): number {
  return Math.round((Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / DAY_MS) + 1;
}

/**
 * Informes (LCV-HU-20, D49), solo Administrador: selector de mes (Signal Form) y rango libre opcional que lo
 * reemplaza; indicadores, ranking de productos, medios de pago, detalle de cuentas con "Reimprimir" (misma tirilla
 * de HU-18) y exportación a Excel. El informe se recarga cada vez que el filtro es válido y cambia.
 */
@Component({
  selector: 'app-reports-page',
  imports: [CopCurrencyPipe, FormField],
  templateUrl: './reports-page.html',
  styleUrl: './reports-page.scss',
})
export class ReportsPage {
  readonly #reports = inject(ReportsService);
  readonly #billing = inject(BillingService);
  readonly #printer = inject(HtmlPrinter);
  readonly #toast = inject(ToastService);
  #loadSeq = 0;

  /** Por defecto el día actual (from = to = hoy); el mes sigue disponible y reemplaza al rango al elegirlo. */
  protected readonly model = signal<FilterModel>({
    month: businessToday().slice(0, 7),
    from: businessToday(),
    to: businessToday(),
  });
  protected readonly filterForm = form(this.model, (p) => {
    required(p.month, {
      message: MONTH_REQUIRED,
      when: ({ valueOf }) => valueOf(p.from) === '' && valueOf(p.to) === '',
    });
    validate(p.to, ({ value, valueOf }) =>
      (valueOf(p.from) === '') !== (value() === '') ? { kind: 'incomplete', message: RANGE_INCOMPLETE } : undefined,
    );
    validate(p.to, ({ value, valueOf }) => {
      const from = valueOf(p.from);
      const to = value();
      if (from === '' || to === '') {
        return undefined;
      }
      if (from > to) {
        return { kind: 'order', message: RANGE_ORDER };
      }
      return inclusiveDays(from, to) > MAX_RANGE_DAYS ? { kind: 'tooLong', message: RANGE_TOO_LONG } : undefined;
    });
  });

  protected readonly report = signal<MonthlyReport | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  protected readonly exporting = signal(false);
  /** Archivo CSV que se está descargando (HU-26). */
  protected readonly exportingCsv = signal<CsvKind | null>(null);
  /** Número de la factura que se está preparando para imprimir. */
  protected readonly printing = signal<string | null>(null);

  protected readonly csvButtons: readonly { kind: CsvKind; label: string }[] = [
    { kind: 'sales', label: 'Exportar ventas (CSV)' },
    { kind: 'inventory', label: 'Exportar inventario (CSV)' },
    { kind: 'movements', label: 'Exportar movimientos (CSV)' },
    { kind: 'cash', label: 'Exportar caja (CSV)' },
  ];
  protected readonly methodLabel = paymentMethodLabel;
  protected readonly formatTime = formatBusinessDateTime;
  protected readonly noTop = NO_TOP;
  protected readonly noBills = NO_BILLS;

  /** Filtro vigente; null mientras el formulario no es válido. */
  protected readonly query = computed<ReportQuery | null>(() =>
    this.filterForm().valid() ? { ...this.model() } : null,
  );

  /** Etiqueta del periodo del informe cargado: "noviembre de 2026" o "10/11/2026 – 20/11/2026". */
  protected readonly periodLabel = computed(() => {
    const period = this.report()?.period;
    if (!period) {
      return '';
    }
    if (period.month) {
      return monthLabel(period.month);
    }
    return period.from === period.to
      ? formatIsoDate(period.from)
      : `${formatIsoDate(period.from)} – ${formatIsoDate(period.to)}`;
  });

  /** Ranking con el ancho de la barra (relativo al primero) y el porcentaje de las unidades del ranking. */
  protected readonly ranking = computed(() => {
    const top = this.report()?.topProducts ?? [];
    const max = top[0]?.units ?? 1;
    const total = top.reduce((sum, p) => sum + p.units, 0) || 1;
    return top.map((p, i) => ({
      ...p,
      position: i + 1,
      width: Math.max(4, Math.round((p.units / max) * 100)),
      share: Math.round((p.units / total) * 100),
    }));
  });

  constructor() {
    effect(() => {
      const query = this.query();
      if (query) {
        untracked(() => void this.load(query));
      }
    });
  }

  protected hasRange(): boolean {
    return this.model().from !== '' || this.model().to !== '';
  }

  protected isToday(): boolean {
    const today = businessToday();
    return this.model().from === today && this.model().to === today;
  }

  /** Vuelve al día actual (estado inicial de la pantalla). */
  protected resetToToday(): void {
    this.model.update((m) => ({ ...m, from: businessToday(), to: businessToday() }));
  }

  /** Quita el rango: el informe pasa a mostrar el mes elegido. */
  protected clearRange(): void {
    this.model.update((m) => ({ ...m, from: '', to: '' }));
  }

  protected async load(query: ReportQuery): Promise<void> {
    const seq = ++this.#loadSeq;
    this.loadError.set('');
    try {
      const report = await this.#reports.monthly(query);
      if (seq === this.#loadSeq) {
        this.report.set(report);
      }
    } catch (e) {
      if (seq === this.#loadSeq) {
        this.loadError.set(problemMessage(e, REPORT_ERROR));
      }
    } finally {
      if (seq === this.#loadSeq) {
        this.loading.set(false);
      }
    }
  }

  protected async exportExcel(): Promise<void> {
    const query = this.query();
    if (!query) {
      return;
    }
    this.exporting.set(true);
    try {
      const { blob, filename } = await this.#reports.excel(query);
      downloadBlob(blob, filename);
    } catch (e) {
      this.#toast.error(problemMessage(e, EXPORT_ERROR));
    } finally {
      this.exporting.set(false);
    }
  }

  /** HU-26: CSV de ventas, inventario, movimientos o caja con el periodo seleccionado. */
  protected async exportCsv(kind: CsvKind): Promise<void> {
    const query = this.query();
    if (!query) {
      return;
    }
    this.exportingCsv.set(kind);
    try {
      const { blob, filename } = await this.#reports.csv(kind, query);
      downloadBlob(blob, filename);
    } catch (e) {
      this.#toast.error(problemMessage(e, CSV_ERROR));
    } finally {
      this.exportingCsv.set(null);
    }
  }

  protected async reprint(number: string): Promise<void> {
    this.printing.set(number);
    try {
      const bill = await this.#billing.bill(number);
      await this.#printer.print(billHtml(bill));
    } catch (e) {
      this.#toast.error(problemMessage(e, PRINT_ERROR));
    } finally {
      this.printing.set(null);
    }
  }
}
