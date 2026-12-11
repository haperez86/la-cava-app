import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { InventoryRow, Lot } from './inventory.model';
import { MOVEMENTS_URL, productLotsUrl } from './inventory.service';
import { LotDetail } from './lot-detail';

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

const ROW: InventoryRow = {
  productId: 12,
  name: 'Queso costeño',
  icon: null,
  categoryId: 1,
  categoryName: 'Quesos',
  seasonName: null,
  seasonUntil: null,
  available: 70,
  minStock: 0,
  nextExpiresOn: null,
  daysToExpiry: null,
  expiredUnits: 0,
  state: 'AVAILABLE',
  hasExpired: false,
};

const LOT: Lot = {
  id: 4,
  productId: 12,
  productName: 'Queso costeño',
  quantityReceived: 96,
  quantityAvailable: 70,
  expiresOn: '2099-12-31',
  seasonName: null,
  receivedAt: '2026-12-01T15:00:00Z',
  status: 'ACTIVE',
};

describe('LotDetail', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<LotDetail>;
  let root: HTMLElement;

  async function render(row: InventoryRow): Promise<void> {
    TestBed.configureTestingModule({ imports: [LotDetail], providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(LotDetail);
    fixture.componentRef.setInput('row', row);
    fixture.detectChanges();
    http.expectOne(productLotsUrl(12)).flush([LOT]);
    http.expectOne((r) => r.url === MOVEMENTS_URL).flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    await settle();
    await fixture.whenStable();
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  const text = (testid: string) => root.querySelector(`[data-testid="${testid}"]`)?.textContent?.trim();

  afterEach(() => http.verify());

  it('P8 a portion product shows received, available and consumed (received − available) per lot', async () => {
    await render({ ...ROW, portionKind: 'PORTION', portionsPerPresentation: 32 });
    expect(text('lot-received')).toBe('96');
    expect(text('lot-available')).toBe('70');
    expect(text('lot-consumed')).toBe('26');
    expect(root.textContent).toContain('Consumido (porciones)');
  });

  it('P8 a shot product labels the figures as shots', async () => {
    await render({ ...ROW, portionKind: 'SHOT', portionsPerPresentation: 25 });
    expect(root.textContent).toContain('Consumido (shots)');
  });

  it('P8 a product without portions keeps the lot detail as before', async () => {
    await render(ROW);
    expect(root.querySelector('[data-testid="lot-consumed"]')).toBeNull();
    expect(text('lot-qty')).toBe('70 / 96');
  });
});
