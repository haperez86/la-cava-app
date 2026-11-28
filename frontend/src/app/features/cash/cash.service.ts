import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CashCountInput, CashMovement, CashMovementRequest, CashSession } from './cash.model';

export const CASH_URL = '/api/v1/cash';
export const CASH_CURRENT_URL = `${CASH_URL}/current`;
export const CASH_SESSIONS_URL = `${CASH_URL}/sessions`;
export const CASH_MOVEMENTS_URL = `${CASH_CURRENT_URL}/movements`;
export const CASH_COUNT_URL = `${CASH_CURRENT_URL}/count`;
export const CASH_CLOSE_URL = `${CASH_CURRENT_URL}/close`;

/** Caja: turno abierto, apertura, movimientos, conteo y cierre. Las reglas las valida el backend (D44). */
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

  saveCount(counts: readonly CashCountInput[]): Promise<CashSession> {
    return firstValueFrom(this.#http.put<CashSession>(CASH_COUNT_URL, { counts }));
  }

  close(): Promise<CashSession> {
    return firstValueFrom(this.#http.post<CashSession>(CASH_CLOSE_URL, {}));
  }
}
