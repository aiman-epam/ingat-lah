import { Component, ElementRef, inject, signal, viewChild } from '@angular/core';
import {
  FormField,
  email,
  form,
  maxLength,
  required,
  submit,
  validate,
} from '@angular/forms/signals';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError } from '../../core/api/api-types';
import { Auth } from '../../core/session/auth';
import { FieldErrors } from '../../shared/field-errors';
import { ResendVerification } from '../../shared/resend-verification';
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
  imports: [FormField, FieldErrors, RouterLink, ResendVerification],
  template: `
    @if (sentTo(); as address) {
      <section class="mx-auto max-w-sm">
        <h1 #sentHeading tabindex="-1" class="text-2xl font-semibold text-slate-900">
          Check your email
        </h1>
        <p role="status" class="mt-3 text-sm text-slate-700" data-testid="check-email">
          If {{ address }} can sign up, a link is on its way. Open it to turn your account on, then
          log in. It works once and expires in 24 hours.
        </p>
        <div class="mt-4 text-sm">
          <app-resend-verification [email]="address" />
        </div>
        <p class="mt-4 text-sm text-slate-600">
          <a
            routerLink="/login"
            queryParamsHandling="preserve"
            [preserveFragment]="true"
            class="underline"
            >Go to log in</a
          >
        </p>
      </section>
    } @else {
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

          <button type="submit" class="btn-primary w-full" [disabled]="submitting()">
            Sign up
          </button>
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
    }
  `,
})
export class Register {
  private readonly auth = inject(Auth);
  private readonly sentHeading = viewChild<ElementRef<HTMLElement>>('sentHeading');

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
  /** The address the link was asked for. Set once the API accepted the sign-up, taken or not: the answer is the same. */
  protected readonly sentTo = signal('');

  protected async onSubmit(event: Event): Promise<void> {
    event.preventDefault();
    this.formError.set('');
    this.submitting.set(true);
    try {
      await submit(this.form, async () => {
        try {
          await firstValueFrom(this.auth.register(this.model()));
        } catch (caught) {
          return this.fail(caught as ApiError);
        }
        this.sentTo.set(this.model().email.trim());
        // The form is about to go: focus moves to the new heading, so a screen reader reads it.
        queueMicrotask(() => this.sentHeading()?.nativeElement.focus());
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
    // There is no 409: a taken email gets the same answer as a free one.
    const { errors, unmapped } = mapServerErrors(fields, error.fieldErrors);
    if (unmapped.length > 0) {
      this.formError.set(unmapped.join(' '));
    } else if (errors.length === 0 && error.status > 0 && error.status < 500) {
      this.formError.set(error.message);
    }
    return errors;
  }
}
