import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Combo, ComboRequest } from './combo.model';
import { PRODUCTS_URL } from './products.service';

export const comboUrl = (productId: number) => `${PRODUCTS_URL}/${productId}/combo`;

/** Composición de un combo (solo Administrador): GET y PUT que reemplaza todo. */
@Service()
export class ComboService {
  readonly #http = inject(HttpClient);

  get(productId: number): Promise<Combo> {
    return firstValueFrom(this.#http.get<Combo>(comboUrl(productId)));
  }

  /** Listas vacías = quitar la composición. */
  save(productId: number, body: ComboRequest): Promise<Combo> {
    return firstValueFrom(this.#http.put<Combo>(comboUrl(productId), body));
  }
}
