import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormField, form, required } from '@angular/forms/signals';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError } from '../../core/api/api-types';
import { Auth } from '../../core/session/auth';
import { FieldErrors } from '../../shared/field-errors';

/**
 * `/verify#<token>`. Opening it verifies nothing: the person types the password they signed up with and presses the
 * button. A mail scanner cannot use the link, and a link mailed for someone else's sign-up cannot verify an account
 * with their password.
 */
@Component({
  selector: 'app-verify-email',
  imports: [RouterLink, FormField, FieldErrors],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="mx-auto max-w-sm">
      <h1 #heading tabindex="-1" class="text-2xl font-semibold text-slate-900">
        Confirm your email
      </h1>
      <p role="status" class="mt-3 text-sm font-medium text-green-800" data-testid="verified">
        {{ verified() ? 'Your email is confirmed. You can log in now.' : '' }}
      </p>

      @if (verified()) {
        <a routerLink="/login" class="mt-4 inline-block font-medium text-blue-700 underline"
          >Go to log in</a
        >
      } @else if (!token() || rejected()) {
        <p role="alert" class="mt-3 text-sm text-red-700" data-testid="bad-link">
          This link does not work, or that is not the password you signed up with. It may have
          expired or been used, or you may have signed up again since. Sign up again to get a new
          link.
        </p>
        <a routerLink="/register" class="mt-4 inline-block font-medium text-blue-700 underline"
          >Sign up again</a
        >
      } @else {
        <p class="mt-3 text-sm text-slate-600">
          Type the password you signed up with, then press the button to turn your account on.
        </p>
        <form class="mt-4 space-y-4" novalidate (submit)="confirm($event)">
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
          </div>
          @if (error()) {
            <p role="alert" class="text-sm text-red-700" data-testid="error">{{ error() }}</p>
          }
          <button
            type="submit"
            class="btn-primary"
            data-testid="confirm"
            [attr.aria-disabled]="confirming()"
          >
            Confirm my email
          </button>
        </form>
      }
    </section>
  `,
})
export class VerifyEmail {
  private readonly auth = inject(Auth);
  private readonly route = inject(ActivatedRoute);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  /** A signal, because opening a second link in the same tab changes only this. */
  protected readonly token = toSignal(this.route.fragment, {
    initialValue: this.route.snapshot.fragment,
  });
  protected readonly model = signal({ password: '' });
  protected readonly form = form(this.model, (path) => {
    required(path.password, { message: 'Enter your password.' });
  });
  // What happened belongs to one token. Another token starts over.
  protected readonly verified = linkedSignal({ source: this.token, computation: () => false });
  protected readonly rejected = linkedSignal({ source: this.token, computation: () => false });
  protected readonly error = linkedSignal({ source: this.token, computation: () => '' });
  protected readonly confirming = signal(false);

  protected async confirm(event: Event): Promise<void> {
    event.preventDefault();
    const token = this.token();
    const password = this.model().password;
    if (!token || this.confirming()) {
      return;
    }
    if (password === '') {
      this.form.password().markAsTouched();
      return;
    }
    this.error.set('');
    this.confirming.set(true);
    try {
      await firstValueFrom(this.auth.verifyEmail(token, password));
      if (this.token() === token) {
        // The form is about to go.
        this.heading().nativeElement.focus();
        this.verified.set(true);
      }
    } catch (caught) {
      const { status, message } = caught as ApiError;
      if (this.token() !== token) {
        return;
      }
      // Unknown, expired and used links and a wrong password are one 404. A 400 is a token of the wrong shape.
      if (status === 400 || status === 404) {
        this.heading().nativeElement.focus();
        this.rejected.set(true);
      } else if (status > 0 && status < 500 && status !== 401) {
        // Lost connections and 5xx are the shell banner's to show.
        this.error.set(message);
      }
    } finally {
      this.confirming.set(false);
    }
  }
}
