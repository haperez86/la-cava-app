import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { AuthService } from '../../core/auth/auth.service';
import { ROLE_LABELS } from '../../core/auth/role';
import { problemMessage } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { PasswordDialog } from './password-dialog';
import { UserForm } from './user-form';
import { User } from './user.model';
import { USERS_URL, UserService } from './user.service';

/** Usuarios (solo Administrador, LCV-HU-21): lista, nuevo usuario, activar o desactivar y restablecer contraseña. */
@Component({
  selector: 'app-users-page',
  imports: [UserForm, PasswordDialog],
  templateUrl: './users-page.html',
  styleUrl: './users-page.scss',
})
export class UsersPage {
  readonly #service = inject(UserService);
  readonly #toast = inject(ToastService);
  readonly #auth = inject(AuthService);

  protected readonly users = httpResource<User[]>(() => USERS_URL);
  protected readonly rows = computed(() => (this.users.hasValue() ? this.users.value() : []));
  protected readonly roleLabels = ROLE_LABELS;
  /** Id de la sesión, para marcar "(tú)". */
  protected readonly myId = computed(() => this.#auth.user()?.id ?? null);
  protected readonly creating = signal(false);
  protected readonly resetting = signal<User | null>(null);
  protected readonly busyId = signal<number | null>(null);

  protected onCreated(user: User): void {
    this.creating.set(false);
    this.#toast.success(`Usuario ${user.username} creado.`);
    this.users.reload();
  }

  protected onPasswordReset(): void {
    const user = this.resetting();
    this.resetting.set(null);
    this.#toast.success(`Contraseña de ${user?.username ?? 'el usuario'} restablecida.`);
  }

  /** El 409 del último administrador activo llega como toast con el mensaje del backend. */
  protected async toggleActive(user: User): Promise<void> {
    this.busyId.set(user.id);
    try {
      const updated = await this.#service.setActive(user.id, !user.active);
      this.#toast.success(`Usuario ${updated.username} ${updated.active ? 'activado' : 'desactivado'}.`);
      this.users.reload();
    } catch (e) {
      this.#toast.error(problemMessage(e, 'No se pudo cambiar el estado del usuario.'));
    } finally {
      this.busyId.set(null);
    }
  }
}
