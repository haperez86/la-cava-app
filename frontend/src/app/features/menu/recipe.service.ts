import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { PRODUCTS_URL } from './products.service';

export interface RecipeLine {
  readonly ingredientId: number;
  readonly ingredientName: string;
  /** Unidad de control del insumo (solo lectura). */
  readonly unit: string;
  readonly quantity: number;
}

export interface Recipe {
  readonly productId: number;
  readonly lines: readonly RecipeLine[];
}

export interface RecipeLineRequest {
  readonly ingredientId: number;
  readonly quantity: number;
}

export const recipeUrl = (productId: number) => `${PRODUCTS_URL}/${productId}/recipe`;

/** Receta de un producto (solo Administrador): GET y PUT que reemplaza todas las líneas. */
@Service()
export class RecipeService {
  readonly #http = inject(HttpClient);

  get(productId: number): Promise<Recipe> {
    return firstValueFrom(this.#http.get<Recipe>(recipeUrl(productId)));
  }

  /** Lista vacía = quitar la receta. */
  save(productId: number, lines: readonly RecipeLineRequest[]): Promise<Recipe> {
    return firstValueFrom(this.#http.put<Recipe>(recipeUrl(productId), { lines }));
  }
}
