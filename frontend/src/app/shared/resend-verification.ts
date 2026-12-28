import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError } from '../core/api/api-types';
import { Auth } from '../core/session/auth';

/** "Send the link again", for the sign-up page and for a login that was refused. The answer is the same for any email. */
@Component({
  selector: 'app-resend-verification',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      type="button"
      class="font-medium text-blue-700 underline"
      data-testid="resend"
      [attr.aria-disabled]="sending()"
      (click)="resend()"
    >
      Send the link again
    </button>
    <p role="status" class="mt-2 text-sm text-slate-700" data-testid="resend-status">
      {{ status() }}
    </p>
  `,
})
export class ResendVerification {
  private readonly auth = inject(Auth);

  readonly email = input.required<string>();
  protected readonly sending = signal(false);
  protected readonly status = signal('');

  protected async resend(): Promise<void> {
    if (this.sending()) {
      return;
    }
    this.status.set('');
    this.sending.set(true);
    try {
      await firstValueFrom(this.auth.resendVerification(this.email()));
      this.status.set('If your account is waiting for its link, a new one is on its way.');
    } catch (caught) {
      const { status, message } = caught as ApiError;
      // Lost connections and 5xx are the shell banner's to show.
      if (status > 0 && status < 500 && status !== 401) {
        this.status.set(message);
      }
    } finally {
      this.sending.set(false);
    }
  }
}
