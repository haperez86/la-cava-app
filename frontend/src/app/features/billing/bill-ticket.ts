import { escapeHtml, TICKET_CSS } from '../../core/print/ticket';
import { formatBusinessDateTime } from '../../shared/dates/business-date';
import { formatCop } from '../../shared/pipes/cop-currency.pipe';
import { Bill } from './billing.model';
import { paymentMethodLabel } from './payment-method';

export const NOT_ELECTRONIC_LEGEND = 'Documento no electrónico: no es factura electrónica validada por la DIAN.';

/**
 * Factura en tirilla de 80 mm (spec §7, D15, D47; idea de la factura de la demo): datos del negocio, número, fecha,
 * mesa, mesero(s), cajero, cliente, ítems consolidados (cantidad, precio unitario y valor), total, medio de pago,
 * aprobación o referencia de la transferencia, recibido y vueltas, y la leyenda de documento no electrónico. Todo texto de usuario se escapa.
 */
export function billHtml(bill: Bill): string {
  const lines = bill.lines
    .map(
      (line) =>
        `<tr><td><b>${escapeHtml(line.quantity)}</b></td><td>${escapeHtml(line.productName)}<br><span class="sm">${escapeHtml(
          formatCop(line.unitPrice),
        )} c/u</span></td><td class="r">${escapeHtml(formatCop(line.subtotal))}</td></tr>`,
    )
    .join('');
  const business = bill.business;
  const approval = bill.approvalCode ? `<br>Aprobación datáfono: ${escapeHtml(bill.approvalCode)}` : '';
  const referenceTitle = bill.paymentMethod === 'TRANSFER' ? 'transferencia' : paymentMethodLabel(bill.paymentMethod);
  const reference = bill.transferReference
    ? `<br>Referencia ${escapeHtml(referenceTitle)}: ${escapeHtml(bill.transferReference)}`
    : '';
  const cash =
    bill.paymentMethod === 'CASH' && bill.receivedAmount !== null
      ? `<br>Recibido: ${escapeHtml(formatCop(bill.receivedAmount))}<br>Vueltas: ${escapeHtml(formatCop(bill.changeAmount ?? 0))}`
      : '';
  const email = bill.customerEmail ? `<br>Correo: ${escapeHtml(bill.customerEmail)}` : '';
  // HU-39 CA1: una cuenta de cliente imprime "Cuenta: Nombre · Ticket N"; una mesa, "Mesa: N".
  const accountLine = bill.tableNumber > 0
    ? `Mesa: <b>${escapeHtml(bill.tableNumber)}</b>`
    : `Cuenta: <b>${escapeHtml(bill.accountLabel)}</b>`;
  const waiters = bill.waiterNames.length ? bill.waiterNames.map(escapeHtml).join(', ') : '—';
  return (
    `<!doctype html><html lang="es"><head><meta charset="utf-8"><title>Factura ${escapeHtml(bill.number)}</title>` +
    `<style>${TICKET_CSS}</style></head><body>` +
    `<h1>${escapeHtml(business.name)}</h1>` +
    `<p class="c sm">${escapeHtml(business.tagline)}<br>NIT ${escapeHtml(business.nit)}<br>${escapeHtml(business.address)}<br>${escapeHtml(business.phone)}</p><hr>` +
    `<p><b>FACTURA DE VENTA</b><br>No. ${escapeHtml(bill.number)}<br>Fecha: ${escapeHtml(formatBusinessDateTime(bill.createdAt))}` +
    `<br>${accountLine}<br>Mesero: ${waiters}<br>Cajero: ${escapeHtml(bill.cashierName || '—')}</p><hr>` +
    `<p>Cliente: ${escapeHtml(bill.customerName || 'Consumidor final')}<br>CC/NIT: ${escapeHtml(bill.customerDoc || '—')}${email}</p>` +
    `<table><thead><tr><th>Cant</th><th>Descripción</th><th class="r">Valor</th></tr></thead><tbody>${lines}</tbody>` +
    `<tfoot><tr class="tot"><td colspan="2">TOTAL</td><td class="r">${escapeHtml(formatCop(bill.total))}</td></tr></tfoot></table><hr>` +
    `<p>Medio de pago: ${escapeHtml(paymentMethodLabel(bill.paymentMethod, bill.legacyTransfer))}${approval}${reference}${cash}</p><hr>` +
    `<p class="c">¡Gracias por su visita!</p><p class="c sm">${escapeHtml(NOT_ELECTRONIC_LEGEND)}</p></body></html>`
  );
}
