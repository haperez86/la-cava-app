import { Component, computed, inject } from '@angular/core';
import { AuthService } from '../../core/auth/auth.service';
import { WaiterTabs } from './waiter-tabs';

/**
 * `/mesas` (D25), acceso "Cuentas" (LCV-HU-38, D65). El mesero ve "Mis cuentas" (LCV-HU-37); el cajero y el administrador usan la misma
 * vista de cuentas (`app-waiter-tabs`). Las mesas fijas y sus QR quedan ocultos para todos los roles: el código
 * de `tables-admin` (HU-07), `tables-board` (HU-09) y `waiter-tables` (HU-08) sigue en el repositorio sin enrutar.
 */
@Component({
  selector: 'app-tables-page',
  imports: [WaiterTabs],
  template: `
    @switch (role()) {
      @case ('WAITER') {
        <app-waiter-tabs />
      }
      @case ('ADMIN') {
        <app-waiter-tabs />
      }
      @case ('CASHIER') {
        <app-waiter-tabs />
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
