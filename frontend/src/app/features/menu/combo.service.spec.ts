import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ComboService, comboUrl } from './combo.service';

describe('ComboService', () => {
  let http: HttpTestingController;
  let service: ComboService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ComboService);
  });

  afterEach(() => http.verify());

  it('P7 get loads the composition of the combo', async () => {
    const promise = service.get(7);
    const req = http.expectOne(comboUrl(7));
    expect(req.request.method).toBe('GET');
    expect(comboUrl(7)).toBe('/api/v1/products/7/combo');
    req.flush({
      components: [{ productId: 3, productName: 'Tabla', quantity: 1 }],
      groups: [{ id: 1, name: 'Bebida', options: [{ productId: 4, productName: 'Cerveza', active: true }] }],
    });
    const combo = await promise;
    expect(combo.components[0].productName).toBe('Tabla');
    expect(combo.groups[0].options[0].productName).toBe('Cerveza');
  });

  it('P7 save replaces everything with PUT { components, groups }', async () => {
    const body = {
      components: [{ productId: 3, quantity: 2 }],
      groups: [{ name: 'Bebida', options: [{ productId: 4, active: true }] }],
    };
    const promise = service.save(7, body);
    const req = http.expectOne(comboUrl(7));
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(body);
    req.flush({ components: [], groups: [] });
    await promise;
  });

  it('P7 save with empty lists removes the composition', async () => {
    const promise = service.save(7, { components: [], groups: [] });
    const req = http.expectOne(comboUrl(7));
    expect(req.request.body).toEqual({ components: [], groups: [] });
    req.flush({ components: [], groups: [] });
    const combo = await promise;
    expect(combo.components).toEqual([]);
    expect(combo.groups).toEqual([]);
  });
});
