import { CdkTrapFocus } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, output, signal } from '@angular/core';
import { FieldTree, FormField, ValidationError, form, submit, validate } from '@angular/forms/signals';
import { problemMessage, problemOf } from '../../core/http/problem';
import { ToastService } from '../../core/notifications/toast.service';
import { MAX_PASSWORD, MIN_PASSWORD, User } from './user.model';
import { UserService } from './user.service';

export const PASSWORD_LENGTH_RESET = `La contraseña debe tener entre ${MIN_PASSWORD} y ${MAX_PASSWORD} caracteres.`;

/** Modal "Restablecer contraseña" (LCV-HU-21 CA1). */
@Component({
  selector: 'app-password-dialog',
  imports: [FormField, CdkTrapFocus],
  templateUrl: './password-dialog.html',
  styleUrl: './password-dialog.scss',
  host: { '(document:keydown.escape)': 'onClose()' },
})
export class PasswordDialog {
  readonly #service = inject(UserService);
  readonly #toast = inject(ToastService);

  readonly user = input.required<User>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly submitting = signal(false);
  protected readonly model = signal({ password: '' });
  protected readonly pwForm = form(this.model, (p) => {
    validate(p.password, ({ value }) =>
      value().length >= MIN_PASSWORD && value().length <= MAX_PASSWORD
        ? undefined
        : { kind: 'password', message: PASSWORD_LENGTH_RESET },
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
    await submit(this.pwForm, async () => {
      this.submitting.set(true);
      try {
        await this.#service.resetPassword(this.user().id, this.model().password);
        this.saved.emit();
        return undefined;
      } catch (e) {
        return this.#serverErrors(e);
      } finally {
        this.submitting.set(false);
      }
    });
  }

  #serverErrors(error: unknown): ValidationError.WithOptionalFieldTree[] | undefined {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    const fieldError = status === 400 ? problemOf(error)?.errors?.find((e) => e.field === 'password') : undefined;
    if (fieldError) {
      return [{ kind: 'server', message: fieldError.message, fieldTree: this.pwForm.password }];
    }
    this.#toast.error(problemMessage(error, 'No se pudo restablecer la contraseña.'));
    return undefined;
  }
}
