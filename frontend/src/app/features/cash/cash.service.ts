import { HttpClient, HttpParams } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Page } from '../../shared/http/page';
import {
  CashCountInput,
  CashHistoryMovement,
  CashMovement,
  CashMovementRequest,
  CashMovementType,
  CashSession,
  CashSessionDetail,
  CashSessionStatus,
  CashSessionSummary,
  OpenAccountsSummary,
  ReconciledMethod,
  ReconciliationBill,
  ReportedTotals,
} from './cash.model';

export const CASH_URL = '/api/v1/cash';
export const CASH_CURRENT_URL = `${CASH_URL}/current`;
export const CASH_SESSIONS_URL = `${CASH_URL}/sessions`;
export const CASH_HISTORY_URL = `${CASH_URL}/history`;
export const CASH_MOVEMENTS_URL = `${CASH_CURRENT_URL}/movements`;
export const CASH_COUNT_URL = `${CASH_CURRENT_URL}/count`;
export const CASH_CLOSE_URL = `${CASH_CURRENT_URL}/close`;

/** Filtros del historial de turnos (S16): estado y fechas YYYY-MM-DD (hora de Bogotá); vacío = sin filtrar. */
export interface SessionFilters {
  readonly status?: CashSessionStatus | '';
  readonly from?: string;
  readonly to?: string;
}

/** Filtros del historial de movimientos (S16). */
export interface MovementFilters {
  readonly from?: string;
  readonly to?: string;
  readonly sessionId?: number | null;
  readonly type?: CashMovementType | '';
}

function params(values: Record<string, string | number | null | undefined>): HttpParams {
  let result = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== undefined && value !== null && value !== '') {
      result = result.set(key, String(value));
    }
  }
  return result;
}

/** Caja: turno abierto, apertura, movimientos, conteo, cierre e historial. Las reglas las valida el backend (D44). */
@Service()
export class CashService {
  readonly #http = inject(HttpClient);

  /** `null` cuando la respuesta es 204 (no hay turno abierto). */
  async current(): Promise<CashSession | null> {
    const response = await firstValueFrom(
      this.#http.get<CashSession>(CASH_CURRENT_URL, { observe: 'response' }),
    );
    return response.status === 204 ? null : (response.body ?? null);
  }

  open(openingAmount: number): Promise<CashSession> {
    return firstValueFrom(this.#http.post<CashSession>(CASH_SESSIONS_URL, { openingAmount }));
  }

  addMovement(body: CashMovementRequest): Promise<CashMovement> {
    return firstValueFrom(this.#http.post<CashMovement>(CASH_MOVEMENTS_URL, body));
  }

  /**
   * El conteo y, en el mismo PUT, lo reportado por cada balde (null = pendiente) y las observaciones del arqueo (S16;
   * sin texto no se envían: el backend las deja en null).
   */
  saveCount(
    counts: readonly CashCountInput[],
    reported?: ReportedTotals,
    observations?: string,
  ): Promise<CashSession> {
    const text = observations?.trim() ?? '';
    const body = {
      counts,
      ...(reported?.cardReported != null ? { cardReported: reported.cardReported } : {}),
      ...(reported?.transferReported != null ? { transferReported: reported.transferReported } : {}),
      ...(reported?.nequiReported != null ? { nequiReported: reported.nequiReported } : {}),
      ...(reported?.daviplataReported != null ? { daviplataReported: reported.daviplataReported } : {}),
      ...(reported?.legacyTransferReported != null
        ? { legacyTransferReported: reported.legacyTransferReported }
        : {}),
      ...(text ? { observations: text } : {}),
    };
    return firstValueFrom(this.#http.put<CashSession>(CASH_COUNT_URL, body));
  }

  /** Facturas del turno de un medio, la más reciente primero (CA4 de HU-32). */
  reconciliationBills(
    sessionId: number,
    method: ReconciledMethod,
    page: number,
    size: number,
    legacy = false,
  ): Promise<Page<ReconciliationBill>> {
    return firstValueFrom(
      this.#http.get<Page<ReconciliationBill>>(
        `${CASH_URL}/sessions/${sessionId}/reconciliations/${method}/bills`,
        { params: legacy ? { page, size, legacy: true } : { page, size } },
      ),
    );
  }

  /**
   * Cierra el turno. Con cuentas abiertas hay que enviar la confirmación exacta de lo que se advirtió (S16); sin
   * ellas el cuerpo va vacío.
   */
  close(confirmOpenAccounts?: OpenAccountsSummary | null): Promise<CashSession> {
    const body = confirmOpenAccounts
      ? { confirmOpenAccounts: { count: confirmOpenAccounts.count, total: confirmOpenAccounts.total } }
      : {};
    return firstValueFrom(this.#http.post<CashSession>(CASH_CLOSE_URL, body));
  }

  /** Historial de turnos, el más reciente primero (solo Administrador). */
  sessions(filters: SessionFilters, page: number, size: number): Promise<Page<CashSessionSummary>> {
    return firstValueFrom(
      this.#http.get<Page<CashSessionSummary>>(CASH_SESSIONS_URL, {
        params: params({ status: filters.status, from: filters.from, to: filters.to, page, size }),
      }),
    );
  }

  sessionDetail(id: number): Promise<CashSessionDetail> {
    return firstValueFrom(this.#http.get<CashSessionDetail>(`${CASH_SESSIONS_URL}/${id}`));
  }

  /** Movimientos de caja de todos los turnos, el más reciente primero (solo lectura). */
  movementHistory(
    filters: MovementFilters,
    page: number,
    size: number,
  ): Promise<Page<CashHistoryMovement>> {
    return firstValueFrom(
      this.#http.get<Page<CashHistoryMovement>>(CASH_HISTORY_URL, {
        params: params({
          from: filters.from,
          to: filters.to,
          sessionId: filters.sessionId,
          type: filters.type,
          page,
          size,
        }),
      }),
    );
  }
}
