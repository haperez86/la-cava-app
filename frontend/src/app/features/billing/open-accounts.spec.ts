import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeSseClient } from '../../core/notifications/testing';
import { OpenAccount } from './billing.model';
import { OPEN_ACCOUNTS_URL } from './billing.service';
import { OpenAccounts } from './open-accounts';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const ACCOUNT: OpenAccount = {
  tableId: 7,
  tableNumber: 3,
  items: [
    { productId: 1, productName: 'Tabla de quesos y embutidos para compartir', unitPrice: 15000, quantity: 1, subtotal: 15000 },
    { productId: 2, productName: 'Copa de vino tinto', unitPrice: 18000, quantity: 3, subtotal: 54000 },
  ],
  total: 69000,
  orderCount: 2,
  undeliveredOrders: 0,
};

describe('OpenAccounts layout (estabilizacion H-02)', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<OpenAccounts>;
  let root: HTMLElement;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), fakeSseClient().provider],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(OpenAccounts);
    fixture.componentRef.setInput('shiftOpen', true);
    root = fixture.nativeElement as HTMLElement;
    await settle();
    await fixture.whenStable();
    http.expectOne(OPEN_ACCOUNTS_URL).flush([ACCOUNT]);
    await settle();
    await fixture.whenStable();
  });

  afterEach(() => http.verify());

  it('each item row has a name cell and a nowrap price cell', () => {
    const rows = Array.from(root.querySelectorAll('[data-testid="account-line"]'));
    expect(rows).toHaveLength(2);
    for (const row of rows) {
      expect(row.querySelector('.order-name')).not.toBeNull();
      const price = row.querySelector<HTMLElement>('.price');
      expect(price).not.toBeNull();
      expect(price?.textContent).toMatch(/\$\s?[\d.]+/);
    }
    expect(rows[0].querySelector('.order-name')?.textContent).toContain('Tabla de quesos');
  });

  it('the price keeps white-space: nowrap', () => {
    const price = root.querySelector<HTMLElement>('[data-testid="account-line"] .price') as HTMLElement;
    expect(getComputedStyle(price).whiteSpace).toBe('nowrap');
  });

  it('the foot holds the total and the actions, after the items list', () => {
    const card = root.querySelector('[data-testid="account-card"]') as HTMLElement;
    const items = card.querySelector('.account-items') as HTMLElement;
    const foot = card.querySelector('.account-foot') as HTMLElement;
    expect(items).not.toBeNull();
    expect(foot).not.toBeNull();
    expect(items.querySelectorAll('[data-testid="account-line"]')).toHaveLength(2);
    expect(foot.querySelector('.total-line [data-testid="account-total"]')?.textContent).toContain('69.000');
    expect(foot.querySelector('.account-actions [data-testid="account-detail"]')).not.toBeNull();
    expect(foot.querySelector('.account-actions [data-testid="pay-account"]')).not.toBeNull();
    expect(items.compareDocumentPosition(foot) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(foot.querySelector('[data-testid="account-line"]')).toBeNull();
  });
});
