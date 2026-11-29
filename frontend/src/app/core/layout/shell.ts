import { Component, DestroyRef, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { ROLE_LABELS } from '../auth/role';
import { HealthService } from '../http/health.service';
import { SseClient } from '../notifications/sse-client';
import { BrandLogo } from '../../shared/brand/brand-logo';
import { Icon } from '../../shared/icons/icon';
import { BOTTOM_NAV_SLOTS, NavItem, navItemsFor, navLabel } from './nav-items';
import { WaiterBell } from './waiter-bell';

@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, Icon, BrandLogo, WaiterBell],
  templateUrl: './shell.html',
  styleUrl: './shell.scss',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class Shell {
  readonly #router = inject(Router);
  protected readonly health = inject(HealthService);
  readonly #auth = inject(AuthService);
  protected readonly user = this.#auth.user;
  protected readonly roleLabel = computed(() => ROLE_LABELS[this.#auth.role() ?? 'ADMIN']);
  protected readonly initials = computed(() =>
    (this.user()?.fullName ?? '')
      .split(/\s+/)
      .filter((w) => w.length > 0)
      .slice(0, 2)
      .map((w) => w[0].toUpperCase())
      .join(''),
  );
  /** HU-14: campana con los avisos no leídos (mesero, D42, y Preparación, D43). */
  /** HU-15 (D43) y HU-28: Preparación también ve la campana; ambas son `app-waiter-bell` con contenido por rol. */
  protected readonly hasBell = computed(() => this.#auth.role() !== null);
  /** HU-38: Cajero y Administrador reciben "Cuenta lista para cobrar" en la campana. */
  protected readonly bellKind = computed<'waiter' | 'kitchen' | 'cashier'>(() => {
    const role = this.#auth.role();
    return role === 'WAITER' ? 'waiter' : role === 'KITCHEN' ? 'kitchen' : 'cashier';
  });
  /** Hoja de la campana abierta: eleva la topbar sobre la barra móvil solo entonces (no tapa los modales). */
  protected readonly bellOpen = signal(false);
  protected readonly items = computed(() =>
    navItemsFor(this.#auth.role()).map((item) => ({ ...item, label: navLabel(item, this.#auth.role()) })),
  );

  /** HU-34 (D59): con más de BOTTOM_NAV_SLOTS + 1 accesos, la barra muestra los primeros y el resto va en "Más". */
  protected readonly bottomItems = computed(() => {
    const all = this.items();
    return all.length > BOTTOM_NAV_SLOTS + 1 ? all.slice(0, BOTTOM_NAV_SLOTS) : all;
  });
  protected readonly moreItems = computed(() => this.items().slice(this.bottomItems().length));
  protected readonly moreOpen = signal(false);
  protected readonly moreBtn = viewChild<ElementRef<HTMLButtonElement>>('moreBtn');

  readonly #url = toSignal(
    this.#router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
    ),
    { initialValue: this.#router.url },
  );

  protected readonly title = computed(() => {
    const segment = this.#url().split(/[/?#]/).find((s) => s.length > 0) ?? '';
    return this.items().find((i: NavItem) => i.path === segment)?.label ?? 'La Cava';
  });

  /** "Más" se marca activo cuando la página actual está dentro de la hoja. */
  protected readonly moreActive = computed(() => {
    const segment = this.#url().split(/[/?#]/).find((s) => s.length > 0) ?? '';
    return this.moreItems().some((i) => i.path === segment);
  });

  constructor() {
    this.health.check();
    // HU-13: el canal SSE vive mientras el usuario está dentro de la aplicación.
    const sse = inject(SseClient);
    sse.start();
    inject(DestroyRef).onDestroy(() => sse.stop());
  }

  protected toggleMore(): void {
    this.moreOpen.update((open) => !open);
  }

  protected closeMore(): void {
    this.moreOpen.set(false);
  }

  /** Escape cierra la hoja y devuelve el foco al botón "Más". */
  protected onEscape(): void {
    if (!this.moreOpen()) return;
    this.closeMore();
    this.moreBtn()?.nativeElement.focus();
  }

  protected logout(): void {
    this.#auth.logout();
    void this.#router.navigateByUrl('/login');
  }
}
