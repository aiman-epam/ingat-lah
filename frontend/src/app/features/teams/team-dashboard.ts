import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Page, Task, TaskStatus, Team, TeamMember } from '../../core/api/api-types';
import { LoadError } from '../../shared/load-error';
import { STATUSES } from '../tasks/task-query';
import { EditTeamDescription } from './edit-team-description';
import { StatusDonut } from './status-donut';
import { TeamNav } from './team-nav';

/** The API pages at 100. A team with more members shows the first 100 and says so. */
const MEMBER_LIMIT = 100;

/** The first page of the team's board with `size=1`: only its `totalElements` is read. */
function statusCount(status: TaskStatus, teamId: () => string) {
  const api = inject(ApiClient);
  return {
    status,
    count: rxResource({
      params: () => teamId(),
      stream: ({ params }) =>
        api.get<Page<Task>>('/api/tasks', { teamId: params, status, size: 1 }),
    }),
  };
}

/** A team's first page: who it is, how its tasks are spread over the statuses, and who is in it. */
@Component({
  selector: 'app-team-dashboard',
  imports: [EditTeamDescription, LoadError, RouterLink, StatusDonut, TeamNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a routerLink="/teams" class="text-sm text-blue-700 underline">All teams</a>

    @if (team.error(); as error) {
      @if (isGone(error)) {
        <section class="py-12 text-center" data-testid="gone">
          <p class="text-xl font-semibold text-slate-900">This team is gone, or it isn't yours.</p>
        </section>
      } @else {
        <div class="mt-4"><app-load-error [error]="error" (retry)="team.reload()" /></div>
      }
    } @else if (team.value(); as team) {
      <app-team-nav [teamId]="teamId()" current="dashboard" />

      <div class="mt-4 grid gap-4 md:grid-cols-2">
        <section
          class="rounded border border-slate-200 bg-white p-5 md:col-span-2"
          aria-labelledby="team-title"
          data-testid="info-card"
        >
          <h1
            id="team-title"
            class="text-2xl font-semibold break-words text-slate-900"
            data-testid="team-name"
          >
            {{ team.name }}
          </h1>
          <div class="mt-1 flex flex-wrap items-center gap-3">
            <p class="text-sm text-slate-600" data-testid="role">
              You are {{ team.role === 'LEADER' ? 'the leader' : 'a member' }}
            </p>
            @if (team.role === 'LEADER') {
              <button
                type="button"
                class="btn-small text-sm"
                data-testid="edit-description"
                [attr.aria-label]="'Edit the description of ' + team.name"
                (click)="edit()"
              >
                Edit
              </button>
            }
          </div>
          <p role="status" class="mt-2 text-sm font-medium text-green-800" data-testid="notice">
            {{ notice() }}
          </p>
          @if (team.description) {
            <p
              class="mt-3 whitespace-pre-line break-words text-slate-800"
              data-testid="description"
            >
              {{ team.description }}
            </p>
          } @else {
            <p class="mt-3 text-slate-600" data-testid="no-description">No description yet.</p>
          }
        </section>

        <section
          class="rounded border border-slate-200 bg-white p-5"
          aria-labelledby="status-title"
          data-testid="status-card"
        >
          <h2 id="status-title" class="font-semibold text-slate-900">Tasks by status</h2>
          <div class="mt-4">
            @if (failedCounts().length > 0) {
              <app-load-error [error]="failedCounts()[0].error()" (retry)="retryCounts()" />
            } @else if (counts(); as counts) {
              <app-status-donut [counts]="counts" />
            } @else {
              <p class="text-sm text-slate-600" data-testid="counts-loading">Counting…</p>
            }
          </div>
        </section>

        <section
          class="rounded border border-slate-200 bg-white p-5"
          aria-labelledby="members-title"
          data-testid="members-card"
        >
          <h2 id="members-title" class="font-semibold text-slate-900">Members</h2>
          <div class="mt-4">
            @if (members.error(); as error) {
              <app-load-error [error]="error" (retry)="members.reload()" />
            } @else if (members.value(); as page) {
              <ul class="divide-y divide-slate-100">
                @for (member of page.content; track member.user.id) {
                  <li class="flex items-center justify-between gap-3 py-2" data-testid="member">
                    <span class="min-w-0 break-words text-slate-900" data-testid="member-name">{{
                      member.user.fullName
                    }}</span>
                    <span class="text-sm text-slate-600" data-testid="member-role">{{
                      member.role === 'LEADER' ? 'Leader' : 'Member'
                    }}</span>
                  </li>
                }
              </ul>
              @if (page.totalElements > page.content.length) {
                <p class="mt-2 text-sm text-slate-600" data-testid="members-more">
                  Showing the first {{ page.content.length }} of {{ page.totalElements }} members.
                </p>
              }
            } @else {
              <p class="text-sm text-slate-600" data-testid="members-loading">Loading…</p>
            }
          </div>
        </section>
      </div>

      @if (editing()) {
        <app-edit-team-description [team]="team" (closed)="editing.set(false)" (saved)="saved()" />
      }
    }
  `,
})
export class TeamDashboard {
  // Router input binding fills this from the URL.
  readonly teamId = input.required<string>();

  private readonly api = inject(ApiClient);

  protected readonly editing = signal(false);
  /** The last success message. Another team, or opening the dialog again, clears it. */
  protected readonly notice = linkedSignal({ source: this.teamId, computation: () => '' });

  protected readonly team = rxResource({
    params: () => this.teamId(),
    stream: ({ params }) => this.api.get<Team>(`/api/teams/${encodeURIComponent(params)}`),
  });
  private readonly statusCounts = STATUSES.map((status) => statusCount(status, this.teamId));
  protected readonly members = rxResource({
    params: () => this.teamId(),
    stream: ({ params }) =>
      this.api.get<Page<TeamMember>>(`/api/teams/${encodeURIComponent(params)}/members`, {
        size: MEMBER_LIMIT,
      }),
  });

  protected readonly failedCounts = computed(() =>
    this.statusCounts.map((c) => c.count).filter((count) => count.error()),
  );
  /** All four, or `null` while one is still loading: a ring with one arc missing would mislead. */
  protected readonly counts = computed(() => {
    if (!this.statusCounts.every((c) => c.count.hasValue())) {
      return null;
    }
    return Object.fromEntries(
      this.statusCounts.map((c) => [c.status, c.count.value()!.totalElements]),
    ) as Record<TaskStatus, number>;
  });

  protected edit(): void {
    this.notice.set('');
    this.editing.set(true);
  }

  protected saved(): void {
    this.notice.set('Description saved.');
    this.team.reload();
  }

  protected retryCounts(): void {
    this.failedCounts().forEach((count) => count.reload());
  }

  protected isGone(error: unknown): boolean {
    // A 400 is an id in the URL that is not an id.
    return error instanceof ApiError && (error.status === 404 || error.status === 400);
  }
}
