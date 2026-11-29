import { CdkTrapFocus } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, output, signal } from '@angular/core';
import {
  FieldTree,
  FormField,
  ValidationError,
  form,
  maxLength,
  submit,
  validate,
} from '@angular/forms/signals';
import { Role, ROLE_LABELS } from '../../core/auth/role';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { MAX_NAME, MAX_PASSWORD, MIN_PASSWORD, USERNAME_PATTERN, User } from './user.model';
import { UserService } from './user.service';

export const USERNAME_INVALID =
  'El usuario debe tener de 3 a 30 caracteres: letras sin tilde, números, punto, guion o guion bajo.';
export const NAME_REQUIRED = 'El nombre es obligatorio.';
export const PASSWORD_LENGTH = `La contraseña debe tener entre ${MIN_PASSWORD} y ${MAX_PASSWORD} caracteres.`;

interface UserModel {
  username: string;
  name: string;
  role: Role;
  password: string;
}

/** Modal "Nuevo usuario" (LCV-HU-21 CA1): usuario único, nombre, perfil y contraseña de 8 a 72 caracteres. */
@Component({
  selector: 'app-user-form',
  imports: [FormField, CdkTrapFocus],
  templateUrl: './user-form.html',
  styleUrl: './user-form.scss',
  host: { '(document:keydown.escape)': 'onClose()' },
})
export class UserForm {
  readonly #service = inject(UserService);
  readonly #toast = inject(ToastService);

  readonly saved = output<User>();
  readonly closed = output<void>();

  /** HU-38 (D64): Preparación ya no se asigna a usuarios nuevos. */
  protected readonly roles = (Object.entries(ROLE_LABELS) as [Role, string][]).filter(([role]) => role !== 'KITCHEN');
  protected readonly submitting = signal(false);
  protected readonly model = signal<UserModel>({ username: '', name: '', role: 'WAITER', password: '' });
  protected readonly userForm = form(this.model, (p) => {
    validate(p.username, ({ value }) =>
      USERNAME_PATTERN.test(value().trim()) ? undefined : { kind: 'username', message: USERNAME_INVALID },
    );
    validate(p.name, ({ value }) => (value().trim() ? undefined : { kind: 'name', message: NAME_REQUIRED }));
    maxLength(p.name, MAX_NAME, { message: `Máximo ${MAX_NAME} caracteres.` });
    validate(p.password, ({ value }) =>
      value().length >= MIN_PASSWORD && value().length <= MAX_PASSWORD
        ? undefined
        : { kind: 'password', message: PASSWORD_LENGTH },
    );
  });

  protected errorOf(field: FieldTree<unknown>): string {
    const state = field();
    return state.touched() && state.errors().length ? (state.errors()[0].message ?? '') : '';
  }

  protected onClose(): void {
    if (!this.submitting()) {
      this.closed.emit();
    }
  }

  protected async onSubmit(): Promise<void> {
    await submit(this.userForm, async () => {
      this.submitting.set(true);
      try {
        const m = this.model();
        this.saved.emit(
          await this.#service.create({
            username: m.username.trim(),
            name: m.name.trim(),
            role: m.role,
            password: m.password,
          }),
        );
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  /** 400 por campo → error del campo; 409 (usuario repetido) → error en el usuario; lo demás → toast. */
  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    if (status === 409) {
      return [{ kind: 'server', message: problemMessage(error), fieldTree: this.userForm.username }];
    }
    const errors = status === 400 ? (problemOf(error)?.errors ?? []) : [];
    const targets: Record<string, FieldTree<unknown>> = {
      username: this.userForm.username,
      name: this.userForm.name,
      role: this.userForm.role,
      password: this.userForm.password,
    };
    const mapped: ValidationError.WithOptionalFieldTree[] = [];
    for (const { field, message } of errors) {
      if (targets[field]) {
        mapped.push({ kind: 'server', message, fieldTree: targets[field] });
      }
    }
    if (mapped.length) {
      return mapped;
    }
    this.#toast.error(problemMessage(error, 'No se pudo crear el usuario.'));
    return undefined;
  }
}
