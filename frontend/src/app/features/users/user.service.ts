import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { User, UserCreate } from './user.model';

export const USERS_URL = '/api/v1/users';

/** Gestión de usuarios (LCV-HU-21): crear, activar o desactivar y restablecer la contraseña. */
@Injectable({ providedIn: 'root' })
export class UserService {
  readonly #http = inject(HttpClient);

  create(body: UserCreate): Promise<User> {
    return firstValueFrom(this.#http.post<User>(USERS_URL, body));
  }

  setActive(id: number, active: boolean): Promise<User> {
    return firstValueFrom(this.#http.patch<User>(`${USERS_URL}/${id}/active`, { active }));
  }

  resetPassword(id: number, password: string): Promise<void> {
    return firstValueFrom(this.#http.post<void>(`${USERS_URL}/${id}/password`, { password }));
  }
}
