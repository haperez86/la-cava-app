import { Role } from '../../core/auth/role';

/** Usuario del listado (`GET /users`). */
export interface User {
  readonly id: number;
  readonly username: string;
  readonly fullName: string;
  readonly role: Role;
  readonly active: boolean;
}

/** Cuerpo de `POST /users` (LCV-HU-21, D50). */
export interface UserCreate {
  readonly username: string;
  readonly name: string;
  readonly role: Role;
  readonly password: string;
}

/** Reglas compartidas con el backend (D50). */
export const MIN_PASSWORD = 8;
export const MAX_PASSWORD = 72;
export const MAX_NAME = 80;
export const USERNAME_PATTERN = /^[A-Za-z0-9._-]{3,30}$/;
