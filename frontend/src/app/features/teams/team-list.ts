import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormField, form, maxLength, required, submit, validate } from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, CreateTeamRequest, Invite, Page, Team } from '../../core/api/api-types';
import { announcement } from '../../shared/announcement';
import { FieldErrors } from '../../shared/field-errors';
import { LoadError } from '../../shared/load-error';
import { Pager } from '../../shared/pager';
import { Noun, PAGE_SIZE, parsePage } from '../../shared/paging';
import { reloadAfterChange } from '../../shared/reload-after-change';
import { mapServerErrors } from '../../shared/server-errors';

const NAME_MAX = 100;
const DESCRIPTION_MAX = 500;
const TEAMS: Noun = { one: 'team', many: 'teams' };

/** An invite link that was just made. It exists only here: the server keeps a hash. */
interface ShownInvite {
  link: string;
  expires: string;
  /** What happened on the last Copy. */
  copy: string;
}

@Component({
  selector: 'app-team-list',
  imports: [FormField, FieldErrors, LoadError, Pager, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 #heading tabindex="-1" class="text-2xl font-semibold text-slate-900">Teams</h1>

    <p role="status" class="mt-3 text-sm font-medium text-green-800" data-testid="notice">
      {{ notice() }}
    </p>
    @if (actionError()) {
      <p role="alert" class="mt-3 text-sm text-red-700" data-testid="action-error">
        {{ actionError() }}
      </p>
    }

    <form class="mt-4 max-w-sm" novalidate aria-label="New team" (submit)="create($event)">
      <label class="block text-sm font-medium text-slate-700" for="name">Team name</label>
      <input id="name" autocomplete="off" class="field" [formField]="form.name" />
      <app-field-errors [field]="form.name" />
      <label class="mt-3 block text-sm font-medium text-slate-700" for="description"
        >Description <span class="font-normal text-slate-600">(optional)</span></label
      >
      <textarea id="description" rows="3" class="field" [formField]="form.description"></textarea>
      <app-field-errors [field]="form.description" />
      <button
        type="submit"
        class="btn-primary mt-3"
        data-testid="create"
        [attr.aria-disabled]="creating()"
      >
        Create team
      </button>
    </form>

    <p class="sr-only" aria-live="polite" data-testid="announce">{{ announcement() }}</p>
    <div class="mt-6">
      @if (teams.error(); as error) {
        <app-load-error [error]="error" (retry)="teams.reload()" />
      } @else if (teams.isLoading() && !teams.hasValue()) {
        <p class="text-slate-600" data-testid="loading">Loading your teams…</p>
      } @else if (teams.value(); as page) {
        @if (page.content.length === 0) {
          <section class="py-12 text-center" data-testid="empty">
            @if (page.totalElements > 0) {
              <p class="text-slate-600">This page is past the end of your teams.</p>
              <button
                type="button"
                class="mt-4 font-medium text-blue-700 underline"
                data-testid="first-page"
                (click)="goTo(0)"
              >
                Back to the first page
              </button>
            } @else {
              <p class="text-xl font-semibold text-slate-900">No teams yet. A party of one.</p>
              <p class="mt-2 text-slate-600">Name one above, then invite people to it.</p>
            }
          </section>
        } @else {
          @if (leadsOne()) {
            <p id="invite-hint" class="mb-2 text-sm text-slate-600">
              A new invite link replaces the old one: the old link stops working.
            </p>
          }
          <ul class="divide-y divide-slate-200 rounded border border-slate-200 bg-white">
            @for (team of page.content; track team.id) {
              <li class="p-3" data-testid="team">
                <div class="flex flex-wrap items-center gap-3">
                  <span class="min-w-0 flex-1 font-medium break-words text-slate-900">{{
                    team.name
                  }}</span>
                  <span class="text-sm text-slate-600" data-testid="role">{{
                    team.role === 'LEADER' ? 'Leader' : 'Member'
                  }}</span>
                  <a
                    class="btn-small text-sm"
                    data-testid="open"
                    [routerLink]="['/teams', team.id]"
                    [attr.aria-label]="'Open ' + team.name"
                    >Open</a
                  >
                  @if (team.role === 'LEADER') {
                    <button
                      type="button"
                      class="btn-small text-sm"
                      data-testid="invite"
                      aria-describedby="invite-hint"
                      [attr.aria-label]="inviteLabel(team) + ': ' + team.name"
                      [attr.aria-disabled]="busy().has(team.id)"
                      (click)="makeLink(team)"
                    >
                      {{ inviteLabel(team) }}
                    </button>
                  }
                </div>
                @if (team.role === 'LEADER' && invites().get(team.id); as invite) {
                  <div class="mt-3" data-testid="invite-panel">
                    <label class="block text-sm text-slate-700" [for]="'invite-' + team.id"
                      >Invite link for {{ team.name }}</label
                    >
                    <div class="flex items-start gap-2">
                      <input
                        readonly
                        class="field"
                        [id]="'invite-' + team.id"
                        [value]="invite.link"
                      />
                      <button
                        type="button"
                        class="btn-secondary mt-1 shrink-0"
                        data-testid="copy"
                        [attr.aria-label]="'Copy the invite link for ' + team.name"
                        (click)="copy(team.id, invite.link)"
                      >
                        Copy
                      </button>
                    </div>
                    <p class="mt-1 text-xs text-slate-600">
                      Copy it now, it is shown only once. It works until {{ invite.expires }}.
                    </p>
                    <p role="status" class="mt-1 text-sm text-slate-700" data-testid="copy-status">
                      {{ invite.copy }}
                    </p>
                  </div>
                }
              </li>
            }
          </ul>
          <app-pager [page]="page" [unit]="unit" (go)="goTo($event)" />
        }
      }
    </div>
  `,
})
export class TeamList {
  // Router input binding fills this from the URL query.
  readonly page = input<string>();

  private readonly api = inject(ApiClient);
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly format = new Intl.DateTimeFormat(undefined, {
    dateStyle: 'medium',
    timeStyle: 'short',
  });

  protected readonly unit = TEAMS;
  private readonly pageNumber = computed(() => parsePage(this.page()));
  protected readonly teams = rxResource({
    params: () => this.pageNumber(),
    stream: ({ params }) =>
      this.api.get<Page<Team>>('/api/teams', { page: params, size: PAGE_SIZE }),
  });
  protected readonly announcement = announcement(this.teams, 'teams', TEAMS);
  private readonly markStale = reloadAfterChange(this.teams);
  protected readonly leadsOne = computed(
    () =>
      this.teams.hasValue() && !!this.teams.value()?.content.some((team) => team.role === 'LEADER'),
  );

  /** The last success message and error. Another page clears them. */
  protected readonly notice = linkedSignal({ source: this.pageNumber, computation: () => '' });
  protected readonly actionError = linkedSignal({ source: this.pageNumber, computation: () => '' });

  protected readonly model = signal({ name: '', description: '' });
  protected readonly form = form(this.model, (path) => {
    required(path.name, { message: 'Give the team a name.' });
    validate(path.name, ({ value }) =>
      value() !== '' && value().trim() === ''
        ? { kind: 'blank', message: 'Give the team a name.' }
        : undefined,
    );
    maxLength(path.name, NAME_MAX, { message: `Keep the name to ${NAME_MAX} characters.` });
    maxLength(path.description, DESCRIPTION_MAX, {
      message: `Keep the description to ${DESCRIPTION_MAX} characters.`,
    });
  });
  protected readonly creating = signal(false);

  /** Teams with a link request in flight. A second one would replace the link the first one shows. */
  protected readonly busy = signal<ReadonlySet<string>>(new Set());
  /** Kept while the page is open, also across pages of the list: a link is shown only once. */
  protected readonly invites = signal<ReadonlyMap<string, ShownInvite>>(new Map());

  protected async create(event: Event): Promise<void> {
    event.preventDefault();
    if (this.creating()) {
      return;
    }
    this.notice.set('');
    this.actionError.set('');
    this.creating.set(true);
    try {
      await submit(this.form, async () => {
        const description = this.model().description.trim();
        // A blank description is left out, as the API treats it as none anyway.
        const request: CreateTeamRequest = {
          name: this.model().name.trim(),
          ...(description ? { description } : {}),
        };
        try {
          await firstValueFrom(this.api.post<Team>('/api/teams', request));
        } catch (caught) {
          return this.fail(caught as ApiError);
        }
        // A name typed while the request ran stays.
        if (this.model().name.trim() === request.name) {
          // Focus first: leaving the emptied input later would call the empty name an error.
          this.heading().nativeElement.focus();
          this.form().reset({ name: '', description: '' });
        }
        this.notice.set(`${request.name} is ready. You lead it.`);
        this.markStale();
        return undefined;
      });
    } finally {
      this.creating.set(false);
    }
  }

  protected inviteLabel(team: Team): string {
    return this.invites().has(team.id) ? 'Make a new link' : 'Make invite link';
  }

  protected async makeLink(team: Team): Promise<void> {
    if (this.busy().has(team.id)) {
      return;
    }
    this.notice.set('');
    this.actionError.set('');
    this.setBusy(team.id, true);
    try {
      const invite = await firstValueFrom(this.api.post<Invite>(`/api/teams/${team.id}/invite`));
      // After `#`, so the browser never sends the code to a server or writes it to a log.
      this.show(team.id, {
        link: `${this.document.location.origin}/join#${invite.token}`,
        expires: this.format.format(new Date(invite.expiresAt)),
        copy: '',
      });
      afterNextRender(() => this.linkInput(team.id)?.select(), { injector: this.injector });
    } catch (caught) {
      const error = caught as ApiError;
      this.showError(error);
      // Not the leader any more, or the team is gone: show what is true now.
      if (error.status === 403 || error.status === 404) {
        this.forget(team.id);
        this.markStale();
      }
    } finally {
      this.setBusy(team.id, false);
    }
  }

  protected async copy(teamId: string, link: string): Promise<void> {
    let result = 'Copied.';
    try {
      // Missing outside https and localhost, which throws here too.
      await this.document.defaultView!.navigator.clipboard.writeText(link);
    } catch {
      result = 'Could not copy. The link is selected: copy it yourself.';
      this.linkInput(teamId)?.select();
    }
    const shown = this.invites().get(teamId);
    if (shown?.link === link) {
      this.show(teamId, { ...shown, copy: result });
    }
  }

  protected goTo(page: number): void {
    void this.router.navigate([], { queryParams: { page: page > 0 ? page : null } });
  }

  private linkInput(teamId: string): HTMLInputElement | null {
    const input = this.host.nativeElement.querySelector<HTMLInputElement>(
      `[id="invite-${teamId}"]`,
    );
    input?.focus();
    return input;
  }

  private show(teamId: string, invite: ShownInvite): void {
    this.invites.update((all) => new Map(all).set(teamId, invite));
  }

  private forget(teamId: string): void {
    this.invites.update((all) => {
      const next = new Map(all);
      next.delete(teamId);
      return next;
    });
  }

  private setBusy(teamId: string, busy: boolean): void {
    this.busy.update((all) => {
      const next = new Set(all);
      if (busy) {
        next.add(teamId);
      } else {
        next.delete(teamId);
      }
      return next;
    });
  }

  /** Lost connections and 5xx are the shell banner's to show. */
  private showError(error: ApiError): void {
    if (error.status > 0 && error.status < 500) {
      this.actionError.set(error.message);
    }
  }

  private fail(error: ApiError) {
    const { errors, unmapped } = mapServerErrors(
      { name: this.form.name, description: this.form.description },
      error.fieldErrors,
    );
    if (unmapped.length > 0) {
      this.actionError.set(unmapped.join(' '));
    } else if (errors.length === 0) {
      this.showError(error);
    }
    return errors;
  }
}
