import { HttpClient, HttpParams } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { filenameFromDisposition } from '../../shared/files/download-file';
import { MonthlyReport, ReportQuery } from './report.model';

export const MONTHLY_REPORT_URL = '/api/v1/reports/monthly';
export const MONTHLY_EXCEL_URL = '/api/v1/reports/monthly.xlsx';

/** Parámetros de la petición: `from`/`to` (si están completos) reemplazan a `month`, igual que en el backend. */
export function reportParams(query: ReportQuery): HttpParams {
  return query.from && query.to
    ? new HttpParams().set('from', query.from).set('to', query.to)
    : new HttpParams().set('month', query.month);
}

/** Informe mensual y su Excel. Las reglas del periodo las valida el backend (D49). */
@Service()
export class ReportsService {
  readonly #http = inject(HttpClient);

  monthly(query: ReportQuery): Promise<MonthlyReport> {
    return firstValueFrom(this.#http.get<MonthlyReport>(MONTHLY_REPORT_URL, { params: reportParams(query) }));
  }

  /** Excel del mismo periodo; el nombre sale del encabezado `Content-Disposition`. */
  async excel(query: ReportQuery): Promise<{ blob: Blob; filename: string }> {
    const response = await firstValueFrom(
      this.#http.get(MONTHLY_EXCEL_URL, { params: reportParams(query), observe: 'response', responseType: 'blob' }),
    );
    return {
      blob: response.body as Blob,
      filename: filenameFromDisposition(response.headers.get('Content-Disposition'), 'informe-la-cava.xlsx'),
    };
  }
}
