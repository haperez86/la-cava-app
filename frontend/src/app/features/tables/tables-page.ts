import { Component, computed, inject } from '@angular/core';
import { AuthService } from '../../core/auth/auth.service';
import { TablesAdmin } from './tables-admin';
import { TablesBoard } from './tables-board';
import { WaiterTabs } from './waiter-tabs';

/**
 * `/mesas` (D25). ADMIN gestiona mesas y QR (LCV-HU-07) y ve su estado (LCV-HU-09); el mesero ve "Mis cuentas" (LCV-HU-37, D65:
 * sin mesas fijas ni QR; el código de HU-08 sigue en `waiter-tables.ts` sin enrutar); el cajero ve el estado de las mesas y abre su cuenta (LCV-HU-09).
 */
@Component({
  selector: 'app-tables-page',
  imports: [TablesAdmin, TablesBoard, WaiterTabs],
  template: `
    @switch (role()) {
      @case ('ADMIN') {
        <app-tables-admin />
      }
      @case ('WAITER') {
        <app-waiter-tabs />
      }
      @case ('CASHIER') {
        <app-tables-board />
      }
      @default {
        <h2>Mesas</h2>
        <p class="muted" data-testid="tables-placeholder">Esta pantalla estará disponible próximamente.</p>
      }
    }
  `,
})
export class TablesPage {
  readonly #auth = inject(AuthService);
  protected readonly role = computed(() => this.#auth.role());
}
