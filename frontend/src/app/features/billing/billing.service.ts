import { HttpClient, HttpParams } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { IDEMPOTENCY_HEADER } from '../orders/idempotency-key';
import { Bill, BillSummary, OpenAccount, PayRequest } from './billing.model';

export const BILLING_URL = '/api/v1/billing';
export const OPEN_ACCOUNTS_URL = `${BILLING_URL}/open-accounts`;
export const BILLS_URL = `${BILLING_URL}/bills`;
export const billUrl = (number: string): string => `${BILLS_URL}/${encodeURIComponent(number)}`;
export const payUrl = (tableId: number): string => `${BILLING_URL}/tables/${tableId}/pay`;

/** Cuentas por cobrar y cobro de la cuenta de una mesa. Las reglas las valida el backend (D46). */
@Service()
export class BillingService {
  readonly #http = inject(HttpClient);

  openAccounts(): Promise<OpenAccount[]> {
    return firstValueFrom(this.#http.get<OpenAccount[]>(OPEN_ACCOUNTS_URL));
  }

  pay(tableId: number, body: PayRequest, idempotencyKey?: string): Promise<Bill> {
    const headers = idempotencyKey ? { [IDEMPOTENCY_HEADER]: idempotencyKey } : undefined;
    return firstValueFrom(this.#http.post<Bill>(payUrl(tableId), body, { headers }));
  }

  /** Facturas emitidas hoy (el backend usa su reloj y la hora de Bogotá), la más reciente primero. */
  billsToday(): Promise<BillSummary[]> {
    return firstValueFrom(this.#http.get<BillSummary[]>(BILLS_URL));
  }

  /** Facturas emitidas entre `from` y `to` ('AAAA-MM-DD', inclusivas, hora de Bogotá, por fecha de emisión), la más reciente primero. */
  billsBetween(from: string, to: string): Promise<BillSummary[]> {
    const params = new HttpParams().set('from', from).set('to', to);
    return firstValueFrom(this.#http.get<BillSummary[]>(BILLS_URL, { params }));
  }

  /** Factura completa por número, para reimprimirla. */
  bill(number: string): Promise<Bill> {
    return firstValueFrom(this.#http.get<Bill>(billUrl(number)));
  }
}
