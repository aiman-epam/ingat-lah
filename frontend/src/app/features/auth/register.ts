import { Component, inject, signal } from '@angular/core';
import {
  FormField,
  email,
  form,
  maxLength,
  required,
  submit,
  validate,
} from '@angular/forms/signals';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError } from '../../core/api/api-types';
import { Auth, LoginAfterRegisterError } from '../../core/session/auth';
import { returnTarget } from '../../core/session/guards';
import { FieldErrors } from '../../shared/field-errors';
import { mapServerErrors } from '../../shared/server-errors';

const PASSWORD_MIN_BYTES = 8;
const PASSWORD_MAX_BYTES = 72;
const NAME_MAX = 100;
const EMAIL_MAX = 255;

/** BCrypt reads 72 bytes, not 72 characters, so the check counts bytes like the backend. */
function byteLength(value: string): number {
  return new TextEncoder().encode(value).length;
}

@Component({
  selector: 'app-register',
  imports: [FormField, FieldErrors, RouterLink],
  template: `
    <section class="mx-auto max-w-sm">
      <h1 class="text-2xl font-semibold text-slate-900">Make an account</h1>
      <p class="mt-1 text-sm text-slate-600">Free, and it takes a minute.</p>

      <form class="mt-6 space-y-4" novalidate (submit)="onSubmit($event)">
        <div>
          <label class="block text-sm font-medium text-slate-700" for="fullName">Full name</label>
          <input id="fullName" autocomplete="name" class="field" [formField]="form.fullName" />
          <app-field-errors [field]="form.fullName" />
        </div>
        <div>
          <label class="block text-sm font-medium text-slate-700" for="email">Email</label>
          <input
            id="email"
            type="email"
            autocomplete="email"
            class="field"
            [formField]="form.email"
          />
          <app-field-errors [field]="form.email" />
        </div>
        <div>
          <label class="block text-sm font-medium text-slate-700" for="password">Password</label>
          <input
            id="password"
            type="password"
            autocomplete="new-password"
            class="field"
            [formField]="form.password"
          />
          <p class="mt-1 text-xs text-slate-500">
            8 to 72 bytes. A long one in another script counts more per letter.
          </p>
          <app-field-errors [field]="form.password" />
        </div>

        @if (formError()) {
          <p class="text-sm text-red-700" role="alert">{{ formError() }}</p>
        }

        <button type="submit" class="btn-primary w-full" [disabled]="submitting()">Sign up</button>
      </form>

      <p class="mt-4 text-sm text-slate-600">
        Already have one?
        <a
          routerLink="/login"
          queryParamsHandling="preserve"
          [preserveFragment]="true"
          class="underline"
          >Log in</a
        >
      </p>
    </section>
  `,
})
export class Register {
  private readonly auth = inject(Auth);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly model = signal({ fullName: '', email: '', password: '' });
  protected readonly form = form(this.model, (path) => {
    required(path.fullName, { message: 'Enter your name.' });
    validate(path.fullName, ({ value }) =>
      value() !== '' && value().trim() === ''
        ? { kind: 'blank', message: 'Enter your name.' }
        : undefined,
    );
    maxLength(path.fullName, NAME_MAX, { message: `Keep your name to ${NAME_MAX} characters.` });
    required(path.email, { message: 'Enter your email.' });
    email(path.email, { message: 'That does not look like an email address.' });
    maxLength(path.email, EMAIL_MAX, { message: `Keep your email to ${EMAIL_MAX} characters.` });
    required(path.password, { message: 'Choose a password.' });
    validate(path.password, ({ value }) => {
      const bytes = byteLength(value());
      if (value() === '') {
        return undefined;
      }
      if (bytes < PASSWORD_MIN_BYTES) {
        return { kind: 'tooShort', message: `Use at least ${PASSWORD_MIN_BYTES} bytes.` };
      }
      return bytes > PASSWORD_MAX_BYTES
        ? { kind: 'tooLong', message: `Use at most ${PASSWORD_MAX_BYTES} bytes.` }
        : undefined;
    });
  });
  protected readonly formError = signal('');
  protected readonly submitting = signal(false);

  protected async onSubmit(event: Event): Promise<void> {
    event.preventDefault();
    this.formError.set('');
    this.submitting.set(true);
    try {
      await submit(this.form, async () => {
        try {
          await firstValueFrom(this.auth.register(this.model()));
        } catch (caught) {
          if (caught instanceof LoginAfterRegisterError) {
            this.formError.set(
              'Your account is ready, but logging in failed. Log in with the same details.',
            );
            return undefined;
          }
          return this.fail(caught as ApiError);
        }
        await this.router.navigateByUrl(returnTarget(this.route.snapshot));
        return undefined;
      });
    } finally {
      this.submitting.set(false);
    }
  }

  private fail(error: ApiError) {
    const fields = {
      fullName: this.form.fullName,
      email: this.form.email,
      password: this.form.password,
    };
    // A 409 is a taken email and carries no field map: it belongs on the email input.
    const fieldErrors = error.status === 409 ? { email: error.message } : error.fieldErrors;
    const { errors, unmapped } = mapServerErrors(fields, fieldErrors);
    if (unmapped.length > 0) {
      this.formError.set(unmapped.join(' '));
    } else if (errors.length === 0 && error.status > 0 && error.status < 500) {
      this.formError.set(error.message);
    }
    return errors;
  }
}
