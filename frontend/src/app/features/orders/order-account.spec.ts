import { orderAccount } from './order-account';
import { kitchenAccount } from '../kitchen/comanda-ticket';

describe('orderAccount (formateador compartido)', () => {
  it('F2-UI2 a fixed table is "Mesa N"', () => {
    expect(orderAccount({ tableNumber: 4, accountLabel: undefined })).toEqual({ isTable: true, label: 'Mesa 4' });
  });

  it('F2-UI2 a customer ticket is "Ticket N · Nombre", never "Mesa 0"', () => {
    expect(orderAccount({ tableNumber: 0, accountLabel: 'Laura Gómez · Ticket 12' })).toEqual({
      isTable: false,
      label: 'Ticket 12 · Laura Gómez',
    });
  });

  it('F2-UI2 a ticket without a name is "Ticket N"', () => {
    expect(orderAccount({ tableNumber: 0, accountLabel: 'Ticket 7' }).label).toBe('Ticket 7');
  });

  it('F2-UI2 without a label it falls back to "Cuenta de cliente"', () => {
    expect(orderAccount({ tableNumber: 0, accountLabel: undefined }).label).toBe('Cuenta de cliente');
  });

  it('F2-UI2 kitchenAccount remains an alias of the shared formatter', () => {
    expect(kitchenAccount).toBe(orderAccount);
  });
});
