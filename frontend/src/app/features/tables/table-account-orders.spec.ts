import { TestBed } from '@angular/core/testing';
import { Order } from '../orders/order.model';
import { TableAccountOrders } from './table-account-orders';

describe('TableAccountOrders (P7)', () => {
  it('P7 shows the selections of each item under its name', () => {
    const order: Order = {
      id: 5,
      tableId: 1,
      tableNumber: 3,
      waiterId: 7,
      waiterName: 'Mateo Ruiz',
      status: 'PENDING',
      note: null,
      createdAt: '2026-11-28T20:00:00Z',
      total: 25000,
      items: [
        {
          id: 50,
          productId: 30,
          productName: 'Combo Cerveza y Tapa',
          unitPrice: 25000,
          quantity: 1,
          note: null,
          subtotal: 25000,
          selections: [{ groupName: 'Cerveza', productId: 41, productName: 'Club Colombia' }],
        },
      ],
    };
    const fixture = TestBed.createComponent(TableAccountOrders);
    fixture.componentRef.setInput('account', { orders: [order], total: 25000 });
    fixture.detectChanges();
    const found = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[data-testid="item-selection"]')).map(
      (e) => e.textContent?.trim(),
    );
    expect(found).toEqual(['Cerveza: Club Colombia']);
  });
});
