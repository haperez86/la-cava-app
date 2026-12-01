import { Component, computed, effect, inject, input, linkedSignal, output, signal } from '@angular/core';
import { FieldTree, FormField, applyEach, form, min, submit, validate } from '@angular/forms/signals';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { CopCurrencyPipe, formatCop } from '../../shared/pipes/cop-currency.pipe';
import { ConfirmDialog } from '../inventory/confirm-dialog';
import {
  CashSession,
  DENOMINATIONS,
  OBSERVATIONS_MAX,
  OBSERVATIONS_TOO_LONG,
  ReconciledMethod,
  RECONCILIATION_KEYS,
  RECONCILIATION_STATUS_LABELS,
  ReconciliationKey,
  ReconciliationStatus,
  isLegacyKey,
  methodOfKey,
  reconciliationKey,
  reconciliationLabel,
  reconciliationStatusOf,
} from './cash.model';
import { CashService } from './cash.service';
import { ReconciliationBills } from './reconciliation-bills';

export const CLEAR_COUNT_MESSAGE =
  'Se pondrán en cero todas las cantidades del conteo. Para conservarlo, pulsa "Guardar conteo".';
export const COUNT_QUANTITY_INVALID = 'Ingresa una cantidad entera mayor o igual que cero.';
export const REPORTED_INVALID = 'Ingresa un valor mayor o igual que cero, con máximo 2 decimales.';

const REPORTED_PATTERN = /^\d{1,12}([.,]\d{1,2})?$/;

/** Total reportado escrito: vacío es pendiente (null); si no, un número ≥ 0 o NaN si no es válido. */
export function parseReported(raw: string): number | null {
  const text = raw.trim();
  if (!text) {
    return null;
  }
  return REPORTED_PATTERN.test(text) ? Number(text.replace(',', '.')) : Number.NaN;
}

function reportedError(raw: string): { kind: string; message: string } | undefined {
  const parsed = parseReported(raw);
  return parsed !== null && Number.isNaN(parsed) ? { kind: 'reported', message: REPORTED_INVALID } : undefined;
}

/** Campo del formulario donde se escribe lo reportado de cada balde, y cómo se nombra su input y su etiqueta. */
const REPORTED_FIELDS = {
  CARD: { field: 'cardReported', slug: 'card', noun: 'datáfono' },
  TRANSFER: { field: 'transferReported', slug: 'transfer', noun: 'transferencias' },
  NEQUI: { field: 'nequiReported', slug: 'nequi', noun: 'Nequi' },
  DAVIPLATA: { field: 'daviplataReported', slug: 'daviplata', noun: 'Daviplata' },
  TRANSFER_LEGACY: {
    field: 'legacyTransferReported',
    slug: 'transfer-legacy',
    noun: 'transferencias sin especificar',
  },
} as const;

/** Fila de la conciliación con lo reportado en vivo (lo escrito aún sin guardar). */
export interface ReconciliationRow {
  readonly key: ReconciliationKey;
  readonly method: ReconciledMethod;
  readonly legacy: boolean;
  /** Para los ids del input y de sus errores (`reported-<slug>`). */
  readonly slug: string;
  /** Etiqueta del input: «Reportado <noun>». */
  readonly noun: string;
  readonly label: string;
  readonly expected: number;
  readonly billsCount: number;
  readonly reported: number | null;
  readonly difference: number | null;
  readonly status: ReconciliationStatus;
}

/** CA2: impide escribir signos o exponentes en un input numérico de enteros no negativos. */
export function blockNegativeKeys(event: KeyboardEvent): void {
  if (['-', '+', 'e', 'E', '.', ','].includes(event.key)) {
    event.preventDefault();
  }
}

interface CountLine {
  denomination: number;
  quantity: number;
}

interface CountModel {
  lines: CountLine[];
  /** Reportado por cada balde, como texto: vacío = pendiente. */
  cardReported: string;
  transferReported: string;
  nequiReported: string;
  daviplataReported: string;
  legacyTransferReported: string;
  /** S16: observaciones del arqueo (opcionales, máx. 500). */
  observations: string;
}

/**
 * Conteo de efectivo por denominación (LCV-HU-16 CA1): calcula contado, diferencia y resultado frente al esperado,
 * guarda el conteo y pide el cierre. Cerrar guarda primero el conteo para cerrar siempre con lo que se ve.
 */
@Component({
  selector: 'app-cash-count',
  imports: [FormField, CopCurrencyPipe, ConfirmDialog, ReconciliationBills],
  templateUrl: './cash-count.html',
  styleUrl: './cash-count.scss',
})
export class CashCount {
  readonly #service = inject(CashService);
  readonly #toast = inject(ToastService);

  readonly session = input.required<CashSession>();
  /** Conteo guardado: el padre actualiza su turno. */
  readonly saved = output<CashSession>();
  /** Conteo guardado y listo para confirmar el cierre. */
  readonly closeRequested = output<CashSession>();
  /** Total contado en vivo: el resumen del arqueo vive arriba de la página (CA3). */
  readonly countedChange = output<number>();

  protected readonly blockKeys = blockNegativeKeys;
  protected readonly busy = signal(false);
  protected readonly observationsMax = OBSERVATIONS_MAX;
  protected readonly clearMessage = CLEAR_COUNT_MESSAGE;
  /** "Limpiar conteo" pide confirmación antes de poner las cantidades en cero (HU-33 CA6, D56). */
  protected readonly clearAsked = signal(false);
  protected readonly statusLabels = RECONCILIATION_STATUS_LABELS;
  /** Balde cuyo listado de facturas del turno está abierto (CA4 de HU-32). */
  protected readonly viewingBills = signal<ReconciliationKey | null>(null);
  protected readonly methodOf = methodOfKey;
  protected readonly legacyOf = isLegacyKey;

  /** Cantidades guardadas por denominación; solo cambia cuando cambian de verdad (no al recargar el turno). */
  readonly #savedKey = computed(() =>
    JSON.stringify([
      this.session().counts.map((c) => [c.denomination, c.quantity]),
      this.session().reconciliations.map((r) => [reconciliationKey(r), r.reported]),
      this.session().observations ?? '',
    ]),
  );

  protected readonly model = linkedSignal<string, CountModel>({
    source: this.#savedKey,
    computation: () => ({
      lines: DENOMINATIONS.map((denomination) => ({
        denomination,
        quantity: this.session().counts.find((c) => c.denomination === denomination)?.quantity ?? 0,
      })),
      cardReported: this.#savedReported('CARD'),
      transferReported: this.#savedReported('TRANSFER'),
      nequiReported: this.#savedReported('NEQUI'),
      daviplataReported: this.#savedReported('DAVIPLATA'),
      legacyTransferReported: this.#savedReported('TRANSFER_LEGACY'),
      observations: this.session().observations ?? '',
    }),
  });

  protected readonly countForm = form(this.model, (p) => {
    applyEach(p.lines, (line) => {
      min(line.quantity, 0, { message: COUNT_QUANTITY_INVALID });
      // Un input numérico vacío deja NaN en el modelo: no es una cantidad válida.
      validate(line.quantity, ({ value }) =>
        Number.isInteger(value()) && value() >= 0
          ? undefined
          : { kind: 'quantity', message: COUNT_QUANTITY_INVALID },
      );
    });
    validate(p.cardReported, ({ value }) => reportedError(value()));
    validate(p.transferReported, ({ value }) => reportedError(value()));
    validate(p.nequiReported, ({ value }) => reportedError(value()));
    validate(p.daviplataReported, ({ value }) => reportedError(value()));
    validate(p.legacyTransferReported, ({ value }) => reportedError(value()));
    validate(p.observations, ({ value }) =>
      value().trim().length > OBSERVATIONS_MAX ? { kind: 'observations', message: OBSERVATIONS_TOO_LONG } : undefined,
    );
  });

  /** Datáfono, transferencias, Nequi, Daviplata y (si las hay) históricas, con lo reportado escrito y su estado en vivo. */
  protected readonly rows = computed<ReconciliationRow[]>(() => {
    const model = this.model();
    return [...this.session().reconciliations]
      .sort(
        (a, b) =>
          RECONCILIATION_KEYS.indexOf(reconciliationKey(a)) - RECONCILIATION_KEYS.indexOf(reconciliationKey(b)),
      )
      .map((r) => {
        const key = reconciliationKey(r);
        const typed = parseReported(model[REPORTED_FIELDS[key].field]);
        // Un texto inválido se trata como pendiente: el error del campo impide guardarlo.
        const reported = typed === null || Number.isNaN(typed) ? null : typed;
        return {
          key,
          method: r.paymentMethod,
          legacy: key === 'TRANSFER_LEGACY',
          slug: REPORTED_FIELDS[key].slug,
          noun: REPORTED_FIELDS[key].noun,
          label: reconciliationLabel(r),
          expected: r.expected,
          billsCount: r.billsCount,
          reported,
          difference: reported === null ? null : Math.round((reported - r.expected) * 100) / 100,
          status: reconciliationStatusOf(reported, r.expected),
        };
      });
  });

  protected readonly counted = computed(() =>
    this.model().lines.reduce(
      (sum, l) => sum + l.denomination * (Number.isInteger(l.quantity) && l.quantity > 0 ? l.quantity : 0),
      0,
    ),
  );

  constructor() {
    effect(() => this.countedChange.emit(this.counted()));
  }

  protected subtotal(line: CountLine): number {
    return line.denomination * (Number.isInteger(line.quantity) && line.quantity > 0 ? line.quantity : 0);
  }

  protected clear(): void {
    this.clearAsked.set(false);
    this.model.update((m) => ({
      ...m,
      lines: DENOMINATIONS.map((denomination) => ({ denomination, quantity: 0 })),
    }));
  }

  /** Campo del formulario donde se escribe lo reportado de un balde. */
  protected fieldOf(key: ReconciliationKey): FieldTree<string> {
    return this.countForm[REPORTED_FIELDS[key].field];
  }

  protected toggleBills(key: ReconciliationKey): void {
    this.viewingBills.update((current) => (current === key ? null : key));
  }

  protected labelOf(key: ReconciliationKey): string {
    const row = this.session().reconciliations.find((r) => reconciliationKey(r) === key);
    return row ? reconciliationLabel(row) : '';
  }

  protected money(value: number | null): string {
    return value === null ? '—' : formatCop(value);
  }

  #savedReported(key: ReconciliationKey): string {
    const row = this.session().reconciliations.find((r) => reconciliationKey(r) === key);
    // Un medio sin facturas llega con 0 reportado implícito: se deja vacío para no sugerir un reporte guardado.
    return !row || row.reported === null || (row.billsCount === 0 && row.reported === 0) ? '' : String(row.reported);
  }

  protected onSave(): Promise<void> {
    return this.#persist((session) => {
      this.saved.emit(session);
      this.#toast.success('Conteo guardado.');
    });
  }

  protected onClose(): Promise<void> {
    return this.#persist((session) => {
      this.saved.emit(session);
      this.closeRequested.emit(session);
    });
  }

  async #persist(done: (session: CashSession) => void): Promise<void> {
    await submit(this.countForm, async () => {
      this.busy.set(true);
      try {
        const model = this.model();
        done(
          await this.#service.saveCount(
            model.lines.map((l) => ({ ...l })),
            {
              cardReported: parseReported(model.cardReported),
              transferReported: parseReported(model.transferReported),
              nequiReported: parseReported(model.nequiReported),
              daviplataReported: parseReported(model.daviplataReported),
              legacyTransferReported: parseReported(model.legacyTransferReported),
            },
            model.observations,
          ),
        );
      } catch (e) {
        this.#toast.error(problemMessage(e, 'No se pudo guardar el conteo.'));
      } finally {
        this.busy.set(false);
      }
    });
  }
}
