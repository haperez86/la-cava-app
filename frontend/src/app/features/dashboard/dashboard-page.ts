import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { problemMessage } from '../../core/http/problem';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { ORDER_STATUS_LABEL, ORDER_STATUS_PILL } from '../orders/order.model';
import { TABLE_STAGE_LABEL } from '../tables/table-status';
import { Dashboard } from './dashboard.model';
import { DashboardService } from './dashboard.service';

export const DASHBOARD_ERROR = 'No se pudo cargar el dashboard.';
export const NO_SALES_THIS_MONTH = 'Sin ventas este mes';

/** "N factura(s)" de las ventas de hoy. */
export function billsText(count: number): string {
  return `${count} factura(s)`;
}

/** "N listo(s) para recoger" de los pedidos activos. */
export function readyText(count: number): string {
  return `${count} listo(s) para recoger`;
}

/**
 * Dashboard (LCV-HU-19, D48): tarjetas de CA1 para Administrador y Cajero; el bloque de CA2 solo aparece si la
 * respuesta trae `admin` (el backend no lo envía al cajero) y sus tarjetas enlazan a `/inventario` filtrado.
 * Se refresca ante `order-changed` (D43) y al reconectar el canal SSE.
 */
@Component({
  selector: 'app-dashboard-page',
  imports: [CopCurrencyPipe, RouterLink],
  templateUrl: './dashboard-page.html',
  styleUrl: './dashboard-page.scss',
})
export class DashboardPage {
  readonly #service = inject(DashboardService);

  protected readonly data = signal<Dashboard | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal('');
  protected readonly billsText = billsText;
  protected readonly readyText = readyText;
  protected readonly noSales = NO_SALES_THIS_MONTH;
  protected readonly formatTime = formatBusinessDateTime;
  protected readonly statusLabel = ORDER_STATUS_LABEL;
  protected readonly statusPill = ORDER_STATUS_PILL;
  protected readonly stageLabel = TABLE_STAGE_LABEL;

  constructor() {
    void this.load();
    refreshOnReconnect(() => void this.load());
    refreshOnOrderChange(() => void this.load());
  }

  async load(): Promise<void> {
    this.loadError.set('');
    try {
      this.data.set(await this.#service.load());
    } catch (e) {
      this.loadError.set(problemMessage(e, DASHBOARD_ERROR));
    } finally {
      this.loading.set(false);
    }
  }
}
