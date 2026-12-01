import { Role } from '../auth/role';
import { IconName } from '../../shared/icons/icon';

export interface NavItem {
  readonly path: string;
  readonly label: string;
  readonly icon: IconName;
  readonly title: string;
  /** Roles que ven la opción (especificación §1). */
  readonly roles: readonly Role[];
  /** Etiqueta específica por rol (p. ej. "Mis cuentas" para el mesero). */
  readonly labelByRole?: Partial<Record<Role, string>>;
  /** Resalta solo con coincidencia exacta de la ruta (cuando otra entrada cuelga de ella). */
  readonly exact?: boolean;
}

/** HU-34 (D59): accesos fijos en la barra móvil; el resto va en la hoja "Más" (solo si el rol tiene más de SLOTS + 1). */
export const BOTTOM_NAV_SLOTS = 4;

export const NAV_ITEMS: readonly NavItem[] = [
  { path: 'dashboard', label: 'Dashboard', icon: 'home', title: 'Dashboard', roles: ['ADMIN', 'CASHIER'] },
  {
    path: 'mesas',
    label: 'Cuentas',
    icon: 'tables',
    title: 'Cuentas',
    roles: ['ADMIN', 'CASHIER', 'WAITER'],
    labelByRole: { WAITER: 'Mis cuentas' },
  },
  { path: 'pedidos', label: 'Pedidos', icon: 'orders', title: 'Pedidos', roles: ['ADMIN', 'CASHIER'] },
  { path: 'caja', label: 'Caja', icon: 'cash', title: 'Caja', roles: ['ADMIN', 'CASHIER'] },
  { path: 'arqueo', label: 'Arqueo de caja', icon: 'cash', title: 'Arqueo de caja', roles: ['ADMIN'], exact: true },
  {
    path: 'arqueo/historial',
    label: 'Historial de caja',
    icon: 'cash',
    title: 'Historial de caja',
    roles: ['ADMIN'],
  },
  { path: 'menu', label: 'Menú', icon: 'menu', title: 'Menú y productos', roles: ['ADMIN'] },
  { path: 'inventario', label: 'Inventario', icon: 'inventory', title: 'Inventario', roles: ['ADMIN'] },
  { path: 'informes', label: 'Informes', icon: 'reports', title: 'Informes', roles: ['ADMIN'] },
  { path: 'usuarios', label: 'Usuarios', icon: 'users', title: 'Usuarios', roles: ['ADMIN'] },
];

export function navItemsFor(role: Role | null): readonly NavItem[] {
  return role ? NAV_ITEMS.filter((i) => i.roles.includes(role)) : [];
}

export function navLabel(item: NavItem, role: Role | null): string {
  return (role && item.labelByRole?.[role]) || item.label;
}
