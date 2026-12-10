import { Order } from './order.model';

/**
 * Cuenta del pedido para Preparación, pedidos listos y avisos: «Mesa N» en mesa fija y «Ticket N · Nombre» en cuenta
 * de cliente (el backend manda «Nombre · Ticket N» en `accountLabel` y `tableNumber` = 0; nunca se muestra «Mesa 0»).
 */
export function orderAccount(order: Pick<Order, 'tableNumber' | 'accountLabel'>): { isTable: boolean; label: string } {
  if (order.tableNumber > 0) {
    return { isTable: true, label: `Mesa ${order.tableNumber}` };
  }
  const label = order.accountLabel?.trim() ?? '';
  const match = /^(.*?)\s*·\s*Ticket\s+(\d+)$/i.exec(label);
  if (match) {
    return { isTable: false, label: match[1] ? `Ticket ${match[2]} · ${match[1]}` : `Ticket ${match[2]}` };
  }
  return { isTable: false, label: label || 'Cuenta de cliente' };
}
