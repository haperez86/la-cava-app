import { Component, computed, inject, signal } from '@angular/core';
import { AuthService } from '../../core/auth/auth.service';
import { refreshOnOrderChange, refreshOnReconnect } from '../../core/notifications/sse-client';
import { CopCurrencyPipe } from '../../shared/pipes/cop-currency.pipe';
import { BillSummary, OpenAccount } from '../billing/billing.model';
import { IssuedBills } from '../billing/issued-bills';
import { OpenAccounts } from '../billing/open-accounts';
import { CashService } from './cash.service';

/**
 * Caja `/caja` (HU-33, D52, D56; Administrador y Cajero): tarjetas "Cuentas abiertas", "Total por cobrar",
 * "Facturas hoy" y "Cobrado hoy", cuentas por cobrar (D46) y facturas emitidas hoy. El turno, los movimientos, el
 * conteo y el cierre viven en `/arqueo` (solo Administrador); aquí solo se consulta si hay turno abierto para cobrar.
 */
@Component({
  selector: 'app-cash-page',
  imports: [CopCurrencyPipe, OpenAccounts, IssuedBills],
  templateUrl: './cash-page.html',
  styleUrl: './cash-page.scss',
})
export class CashPage {
  readonly #service = inject(CashService);
  readonly #auth = inject(AuthService);

  /** D52: solo el Administrador abre la caja; el aviso del Cajero no ofrece abrirla. */
  protected readonly isAdmin = computed(() => this.#auth.role() === 'ADMIN');
  protected readonly shiftOpen = signal(false);
  protected readonly shiftLoading = signal(true);
  protected readonly accounts = signal<readonly OpenAccount[]>([]);
  protected readonly bills = signal<readonly BillSummary[]>([]);
  /** Sube tras un cobro para que "Facturas emitidas hoy" se recargue (HU-18). */
  protected readonly billsReload = signal(0);

  protected readonly accountsCount = computed(() => this.accounts().length);
  protected readonly receivable = computed(() => this.accounts().reduce((sum, a) => sum + a.total, 0));
  protected readonly billsCount = computed(() => this.bills().length);
  protected readonly collected = computed(() => this.bills().reduce((sum, b) => sum + b.total, 0));

  constructor() {
    void this.loadShift();
    refreshOnOrderChange(() => void this.loadShift());
    refreshOnReconnect(() => void this.loadShift());
  }

  /** Solo se necesita saber si hay turno abierto (GET /cash/current, permitido a Administrador y Cajero). */
  protected async loadShift(): Promise<void> {
    try {
      this.shiftOpen.set((await this.#service.current()) !== null);
    } catch {
      // Sin respuesta no se sabe si hay turno: el cobro lo valida el servidor (409).
    } finally {
      this.shiftLoading.set(false);
    }
  }

  protected onChanged(): void {
    void this.loadShift();
    this.billsReload.update((n) => n + 1);
  }
}
