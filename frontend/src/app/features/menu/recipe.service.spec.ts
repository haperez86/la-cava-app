import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RecipeService, recipeUrl } from './recipe.service';

describe('RecipeService', () => {
  let http: HttpTestingController;
  let service: RecipeService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(RecipeService);
  });

  afterEach(() => http.verify());

  it('S3 get loads the recipe of the product', async () => {
    const promise = service.get(7);
    const req = http.expectOne(recipeUrl(7));
    expect(req.request.method).toBe('GET');
    req.flush({ productId: 7, lines: [{ ingredientId: 3, ingredientName: 'Ron', unit: 'Ml', quantity: 60 }] });
    expect((await promise).lines[0].ingredientName).toBe('Ron');
  });

  it('S3 save replaces all lines with PUT { lines }', async () => {
    const promise = service.save(7, [{ ingredientId: 3, quantity: 60 }]);
    const req = http.expectOne(recipeUrl(7));
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ lines: [{ ingredientId: 3, quantity: 60 }] });
    req.flush({ productId: 7, lines: [] });
    await promise;
  });

  it('S3 save with no lines removes the recipe', async () => {
    const promise = service.save(7, []);
    const req = http.expectOne(recipeUrl(7));
    expect(req.request.body).toEqual({ lines: [] });
    req.flush({ productId: 7, lines: [] });
    expect((await promise).lines).toEqual([]);
  });
});
