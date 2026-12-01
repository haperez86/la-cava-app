import { Routes } from '@angular/router';
import { authGuard, guestGuard, homeRedirect, roleGuard } from './core/auth/auth.guards';
import { Shell } from './core/layout/shell';

export const routes: Routes = [
  {
    path: 'login',
    title: 'Iniciar sesión · La Cava',
    canActivate: [guestGuard],
    loadComponent: () => import('./features/auth/login').then((m) => m.Login),
  },
  {
    path: '',
    component: Shell,
    canActivate: [authGuard],
    canActivateChild: [roleGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: homeRedirect },
      {
        path: 'dashboard',
        title: 'Dashboard · La Cava',
        data: { roles: ['ADMIN', 'CASHIER'] },
        loadComponent: () => import('./features/dashboard/dashboard-page').then((m) => m.DashboardPage),
      },
      {
        path: 'mesas',
        title: 'Cuentas · La Cava',
        data: { roles: ['ADMIN', 'CASHIER', 'WAITER'] },
        loadComponent: () => import('./features/tables/tables-page').then((m) => m.TablesPage),
      },
      {
        path: 'pedidos',
        title: 'Pedidos · La Cava',
        data: { roles: ['ADMIN', 'CASHIER'] },
        loadComponent: () => import('./features/orders/orders-page').then((m) => m.OrdersPage),
      },
      {
        path: 'caja',
        title: 'Caja · La Cava',
        data: { roles: ['ADMIN', 'CASHIER'] },
        loadComponent: () => import('./features/cash/cash-page').then((m) => m.CashPage),
      },
      {
        path: 'arqueo/historial',
        title: 'Historial de caja · La Cava',
        data: { roles: ['ADMIN'] },
        loadComponent: () => import('./features/cash/cash-history').then((m) => m.CashHistory),
      },
      {
        path: 'arqueo',
        title: 'Arqueo de caja · La Cava',
        data: { roles: ['ADMIN'] },
        loadComponent: () => import('./features/cash/arqueo-page').then((m) => m.ArqueoPage),
      },
      {
        path: 'preparacion',
        title: 'Comandas · La Cava',
        data: { roles: ['ADMIN', 'KITCHEN'] },
        loadComponent: () => import('./features/kitchen/kitchen-page').then((m) => m.KitchenPage),
      },
      {
        path: 'menu',
        title: 'Menú y productos · La Cava',
        data: { roles: ['ADMIN'] },
        loadComponent: () => import('./features/menu/menu-page').then((m) => m.MenuPage),
      },
      {
        path: 'inventario',
        title: 'Inventario · La Cava',
        data: { roles: ['ADMIN'] },
        loadComponent: () => import('./features/inventory/inventory-page').then((m) => m.InventoryPage),
      },
      {
        path: 'usuarios',
        title: 'Usuarios · La Cava',
        data: { roles: ['ADMIN'] },
        loadComponent: () => import('./features/users/users-page').then((m) => m.UsersPage),
      },
      {
        path: 'informes',
        title: 'Informes · La Cava',
        data: { roles: ['ADMIN'] },
        loadComponent: () => import('./features/reports/reports-page').then((m) => m.ReportsPage),
      },
    ],
  },
  { path: '**', redirectTo: homeRedirect },
];
