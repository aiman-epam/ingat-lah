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
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, JoinTeamRequest, Team } from '../../core/api/api-types';

/** `/join#<code>`. Opening it joins nothing: the person presses Join. */
@Component({
  selector: 'app-join-team',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="mx-auto max-w-sm">
      <h1 #heading tabindex="-1" class="text-2xl font-semibold text-slate-900">Join a team</h1>
      <p role="status" class="mt-3 text-sm font-medium text-green-800" data-testid="joined">
        {{ joined() ? 'You joined ' + joined()!.name + '.' : '' }}
      </p>

      @if (joined()) {
        <a routerLink="/teams" class="mt-4 inline-block font-medium text-blue-700 underline"
          >Go to your teams</a
        >
      } @else if (!code() || rejected()) {
        <p role="alert" class="mt-3 text-sm text-red-700" data-testid="bad-link">
          This invite link does not work. Ask the team leader for a new one.
        </p>
      } @else {
        <p class="mt-3 text-sm text-slate-600">
          You have an invite link. Press Join to become a member of the team.
        </p>
        @if (error()) {
          <p role="alert" class="mt-3 text-sm text-red-700" data-testid="error">{{ error() }}</p>
        }
        <button
          type="button"
          class="btn-primary mt-4"
          data-testid="join"
          [attr.aria-disabled]="joining()"
          (click)="join()"
        >
          Join team
        </button>
      }
    </section>
  `,
})
export class JoinTeam {
  private readonly api = inject(ApiClient);
  private readonly route = inject(ActivatedRoute);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  /** A signal, because opening a second invite in the same tab changes only this. */
  protected readonly code = toSignal(this.route.fragment, {
    initialValue: this.route.snapshot.fragment,
  });
  // What happened belongs to one code. Another code starts over.
  protected readonly joined = linkedSignal<unknown, Team | null>({
    source: this.code,
    computation: () => null,
  });
  protected readonly rejected = linkedSignal({ source: this.code, computation: () => false });
  protected readonly error = linkedSignal({ source: this.code, computation: () => '' });
  protected readonly joining = signal(false);

  protected async join(): Promise<void> {
    const code = this.code();
    if (!code || this.joining()) {
      return;
    }
    this.error.set('');
    this.joining.set(true);
    try {
      const request: JoinTeamRequest = { token: code };
      const team = await firstValueFrom(this.api.post<Team>('/api/teams/join', request));
      if (this.code() === code) {
        // The button is about to go.
        this.heading().nativeElement.focus();
        this.joined.set(team);
      }
    } catch (caught) {
      const { status, message } = caught as ApiError;
      if (this.code() !== code) {
        return;
      }
      // Unknown, expired and revoked are one 404. A 400 is a code of the wrong shape.
      if (status === 400 || status === 404) {
        this.heading().nativeElement.focus();
        this.rejected.set(true);
      } else if (status > 0 && status < 500 && status !== 401) {
        // Lost connections and 5xx are the shell banner's to show. A 401 is the session ending:
        // the app is already on its way to `/login`.
        this.error.set(message);
      }
    } finally {
      this.joining.set(false);
    }
  }
}
