import { HttpClient, HttpParams } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { filenameFromDisposition } from '../../shared/files/download-file';
import { MonthlyReport, ReportQuery } from './report.model';

export const MONTHLY_REPORT_URL = '/api/v1/reports/monthly';
export const MONTHLY_EXCEL_URL = '/api/v1/reports/monthly.xlsx';
export const EXPORT_URL = '/api/v1/reports/export';

/** Archivos CSV del Administrador (HU-26, D60); ventas, movimientos y caja usan el periodo, inventario no. */
export type CsvKind = 'sales' | 'inventory' | 'movements' | 'cash';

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

  /** CSV (HU-26): el nombre sale de `Content-Disposition`; el inventario es una foto y no lleva periodo. */
  async csv(kind: CsvKind, query: ReportQuery): Promise<{ blob: Blob; filename: string }> {
    const response = await firstValueFrom(
      this.#http.get(`${EXPORT_URL}/${kind}.csv`, {
        params: kind === 'inventory' ? new HttpParams() : reportParams(query),
        observe: 'response',
        responseType: 'blob',
      }),
    );
    return {
      blob: response.body as Blob,
      filename: filenameFromDisposition(response.headers.get('Content-Disposition'), `${kind}-la-cava.csv`),
    };
  }
}
