import { Component, inject, signal } from '@angular/core';
import { FormField, email, form, required, submit } from '@angular/forms/signals';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError } from '../../core/api/api-types';
import { Auth } from '../../core/session/auth';
import { returnTarget } from '../../core/session/guards';
import { FieldErrors } from '../../shared/field-errors';
import { ResendVerification } from '../../shared/resend-verification';
import { mapServerErrors } from '../../shared/server-errors';

/** The start of the API's message for a login with the right password and an email that is not verified. */
const UNVERIFIED_MESSAGE_START = 'Verify your email first';

@Component({
  selector: 'app-login',
  imports: [FormField, FieldErrors, RouterLink, ResendVerification],
  template: `
    <section class="mx-auto max-w-sm">
      <h1 class="text-2xl font-semibold text-slate-900">Welcome back</h1>
      <p class="mt-1 text-sm text-slate-600">Your tasks missed you.</p>

      <form class="mt-6 space-y-4" novalidate (submit)="onSubmit($event)">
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
            autocomplete="current-password"
            class="field"
            [formField]="form.password"
          />
          <app-field-errors [field]="form.password" />
          <p class="mt-1 text-xs text-slate-500">Forgot your password? A reset is not built yet.</p>
        </div>

        @if (formError()) {
          <p class="text-sm text-red-700" role="alert">{{ formError() }}</p>
        }
        @if (unverifiedEmail(); as address) {
          <div class="text-sm" data-testid="unverified">
            <app-resend-verification [email]="address" />
          </div>
        }

        <button type="submit" class="btn-primary w-full" [disabled]="submitting()">Log in</button>
      </form>

      <p class="mt-4 text-sm text-slate-600">
        New here?
        <a
          routerLink="/register"
          queryParamsHandling="preserve"
          [preserveFragment]="true"
          class="underline"
          >Create an account</a
        >
      </p>
    </section>
  `,
})
export class Login {
  private readonly auth = inject(Auth);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly model = signal({ email: '', password: '' });
  protected readonly form = form(this.model, (path) => {
    required(path.email, { message: 'Enter your email.' });
    email(path.email, { message: 'That does not look like an email address.' });
    required(path.password, { message: 'Enter your password.' });
  });
  protected readonly formError = signal('');
  protected readonly submitting = signal(false);
  /** Set when the password was right but the email is not verified yet (a 403): the page offers a new link. */
  protected readonly unverifiedEmail = signal('');

  protected async onSubmit(event: Event): Promise<void> {
    event.preventDefault();
    this.formError.set('');
    this.unverifiedEmail.set('');
    this.submitting.set(true);
    try {
      await submit(this.form, async () => {
        try {
          await firstValueFrom(this.auth.login(this.model()));
        } catch (caught) {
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
    const { errors, unmapped } = mapServerErrors(
      { email: this.form.email, password: this.form.password },
      error.fieldErrors,
    );
    // A 403 is also what a missing or stale CSRF cookie gets, and that one is not about the email.
    if (error.status === 403 && error.message.startsWith(UNVERIFIED_MESSAGE_START)) {
      this.unverifiedEmail.set(this.model().email.trim());
    }
    if (errors.length === 0 && unmapped.length === 0 && error.status > 0 && error.status < 500) {
      // A wrong password is a 401: the message is the API's. A lost connection or a 5xx is the banner's.
      this.formError.set(error.message);
    }
    this.formError.update((current) => current || unmapped.join(' '));
    return errors;
  }
}
