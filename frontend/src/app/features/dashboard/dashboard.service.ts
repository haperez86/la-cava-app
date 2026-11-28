import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Dashboard } from './dashboard.model';

export const DASHBOARD_URL = '/api/v1/reports/dashboard';

/** Indicadores del día; el backend decide qué campos recibe cada rol (D48). */
@Service()
export class DashboardService {
  readonly #http = inject(HttpClient);

  load(): Promise<Dashboard> {
    return firstValueFrom(this.#http.get<Dashboard>(DASHBOARD_URL));
  }
}
