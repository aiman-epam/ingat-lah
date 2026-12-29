import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  Injector,
  afterNextRender,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { ApiClient } from '../../core/api/api-client';
import { Page, Task, Team } from '../../core/api/api-types';
import { announcement } from '../../shared/announcement';
import { LoadError } from '../../shared/load-error';
import { Pager } from '../../shared/pager';
import { reloadAfterChange } from '../../shared/reload-after-change';
import { statusChanger } from './status-changer';
import {
  HISTORY_SCOPES,
  HistoryQuery,
  HistoryScope,
  parseHistoryQuery,
  toHistoryApiParams,
  toHistoryUrlParams,
} from './task-query';
import { DeleteTask } from './delete-task';
import { TaskChange, TaskChanges } from './task-changes';
import { TaskDetails } from './task-details';
import { TaskRow } from './task-row';
import { RowPopover } from '../../shared/row-popover';

const SCOPE_LABELS: Record<HistoryScope, string> = {
  all: 'All',
  personal: 'Personal',
  team: 'Team',
};

const EMPTY_TEXT: Record<HistoryScope, string> = {
  all: 'Nothing finished yet. No pressure. Some pressure.',
  personal: 'No personal task finished yet.',
  team: 'No team task of yours finished yet.',
};

const SORT_OPTIONS = [
  { value: 'completedAt,desc', label: 'Finished last' },
  { value: 'completedAt,asc', label: 'Finished first' },
  { value: 'createdAt,desc', label: 'Newest first' },
  { value: 'createdAt,asc', label: 'Oldest first' },
  { value: 'dueDate,asc', label: 'Due soonest' },
  { value: 'dueDate,desc', label: 'Due latest' },
  { value: 'priority,desc', label: 'Priority, high first' },
  { value: 'priority,asc', label: 'Priority, low first' },
  { value: 'title,asc', label: 'Title, A to Z' },
  { value: 'title,desc', label: 'Title, Z to A' },
];

/** An instant in the browser's locale and time zone. `DatePipe` would use the app's `en-US`. */
const FINISHED_AT: Intl.DateTimeFormatOptions = { dateStyle: 'medium', timeStyle: 'short' };

@Component({
  selector: 'app-task-history',
  imports: [DeleteTask, LoadError, Pager, RowPopover, TaskDetails, TaskRow],
  providers: [TaskChanges],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 #heading tabindex="-1" class="text-2xl font-semibold text-slate-900">History</h1>

    <p role="status" class="mt-3 text-sm font-medium text-green-800" data-testid="notice">
      {{ notice() }}
    </p>
    @if (actionError()) {
      <p role="alert" class="mt-3 text-sm text-red-700" data-testid="action-error">
        {{ actionError() }}
      </p>
    }

    <div class="mt-4 flex gap-2" role="group" aria-label="Show">
      @for (s of scopes; track s) {
        <button
          type="button"
          class="rounded-full border px-3 py-1 text-sm"
          [class]="
            s === query().scope
              ? 'border-blue-700 bg-blue-700 text-white'
              : 'border-slate-300 bg-white text-slate-700'
          "
          [attr.aria-pressed]="s === query().scope"
          [attr.data-testid]="'scope-' + s"
          (click)="filterBy(s)"
        >
          {{ scopeLabels[s] }}
        </button>
      }
    </div>

    <label class="mt-4 inline-block text-sm text-slate-700">
      Sort
      <select
        id="sort"
        class="mt-1 block rounded border border-slate-300 px-2 py-1"
        (change)="sortBy($event)"
      >
        @for (o of sortOptions; track o.value) {
          <option [value]="o.value" [selected]="o.value === query().sort">{{ o.label }}</option>
        }
      </select>
    </label>

    <p class="sr-only" aria-live="polite" data-testid="announce">{{ announcement() }}</p>
    @if (deleting(); as task) {
      <app-delete-task [task]="task" (closed)="deleting.set(null)" />
    }
    <div class="mt-6">
      @if (tasks.error(); as error) {
        <app-load-error [error]="error" (retry)="tasks.reload()" />
      } @else if (tasks.isLoading() && !tasks.hasValue()) {
        <p class="text-slate-600" data-testid="loading">Loading your history…</p>
      } @else if (tasks.value(); as page) {
        @if (page.content.length === 0) {
          <section class="py-12 text-center" data-testid="empty">
            @if (page.totalElements > 0) {
              <p class="text-slate-600">This page is past the end of the history.</p>
              <button
                type="button"
                class="mt-4 font-medium text-blue-700 underline"
                data-testid="first-page"
                (click)="goTo(0)"
              >
                Back to the first page
              </button>
            } @else {
              <p class="text-xl font-semibold text-slate-900">
                {{ emptyText[query().scope] }}
              </p>
            }
          </section>
        } @else {
          <ul class="divide-y divide-slate-200 rounded border border-slate-200 bg-white">
            @for (task of page.content; track task.id) {
              <li app-task-row [task]="task">
                <app-row-popover [label]="'Details: ' + task.title">
                  <app-task-details
                    [task]="task"
                    [finished]="finishedAt(task)"
                    [team]="task.teamId ? teamName(task.teamId) : ''"
                    [teamLink]="task.teamId ? teamLink(task.teamId) : null"
                  />
                </app-row-popover>
                @if (!task.teamId) {
                  <app-row-popover [label]="'Actions: ' + task.title" kind="menu">
                    <button
                      type="button"
                      class="btn-small text-left"
                      role="menuitem"
                      data-testid="reopen"
                      [attr.aria-label]="'Reopen: ' + task.title"
                      [attr.aria-disabled]="busy().has(task.id)"
                      (click)="reopen(task)"
                    >
                      Reopen
                    </button>
                    <button
                      type="button"
                      class="btn-small text-left text-red-700"
                      role="menuitem"
                      data-testid="delete"
                      [attr.aria-label]="'Delete: ' + task.title"
                      (click)="askToDelete(task)"
                    >
                      Delete
                    </button>
                  </app-row-popover>
                }
              </li>
            }
          </ul>
          <app-pager [page]="page" (go)="goTo($event)" />
        }
      }
    </div>
  `,
})
export class TaskHistory {
  // Router input binding fills these from the URL query.
  readonly sort = input<string>();
  readonly page = input<string>();
  readonly scope = input<string>();

  private readonly api = inject(ApiClient);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly format = new Intl.DateTimeFormat(undefined, FINISHED_AT);

  protected readonly sortOptions = SORT_OPTIONS;
  protected readonly scopes = HISTORY_SCOPES;
  protected readonly scopeLabels = SCOPE_LABELS;
  protected readonly emptyText = EMPTY_TEXT;
  protected readonly query = computed(() =>
    parseHistoryQuery({ sort: this.sort(), page: this.page(), scope: this.scope() }),
  );

  protected readonly tasks = rxResource({
    params: () => toHistoryApiParams(this.query()),
    stream: ({ params }) => this.api.get<Page<Task>>('/api/tasks/history', params),
  });

  /** Once a team row has been seen it stays true, so a new page does not ask for the teams again. */
  private readonly hasTeamRows = linkedSignal<Page<Task> | undefined, boolean>({
    source: () => (this.tasks.hasValue() ? this.tasks.value() : undefined),
    computation: (page, previous) =>
      page ? page.content.some((t) => t.teamId) || !!previous?.value : (previous?.value ?? false),
  });

  /** Team names, asked for only once a row on the page belongs to a team. */
  private readonly teams = rxResource({
    params: () => (this.hasTeamRows() ? true : undefined),
    stream: () => this.api.get<Page<Team>>('/api/teams', { size: 100 }),
  });
  protected readonly announcement = announcement(this.tasks, 'history');

  /** The last success message and error. A new sort or page clears them. */
  protected readonly notice = linkedSignal({ source: this.query, computation: () => '' });
  protected readonly actionError = linkedSignal({ source: this.query, computation: () => '' });

  private readonly statusChange = statusChanger();
  protected readonly busy = this.statusChange.busy;
  private readonly markStale = reloadAfterChange(this.tasks);
  protected readonly deleting = signal<Task | null>(null);

  constructor() {
    inject(TaskChanges)
      .changes.pipe(takeUntilDestroyed())
      .subscribe((change) => this.changed(change));
  }

  protected askToDelete(task: Task): void {
    this.notice.set('');
    this.actionError.set('');
    this.deleting.set(task);
  }

  private changed(change: TaskChange): void {
    this.notice.set(change.message);
    this.actionError.set(change.error ?? '');
    this.markStale();
    if (change.removed) {
      // The row and its menu are about to go.
      afterNextRender(() => this.heading().nativeElement.focus(), { injector: this.injector });
    }
  }

  protected reopen(task: Task): void {
    if (this.busy().has(task.id)) {
      return;
    }
    this.notice.set('');
    this.actionError.set('');
    void this.statusChange.change(task, 'TODO', {
      done: () => {
        this.notice.set('Reopened. It came back for a sequel.');
        // The row and its button are about to go.
        this.heading().nativeElement.focus();
        this.markStale();
      },
      failed: (message, status) => {
        this.actionError.set(message);
        if (status === 404) {
          this.markStale();
        }
      },
    });
  }

  /** The dashboard of a team the user is in. A team they left is not in their list, so it has no link. */
  protected teamLink(teamId: string): readonly string[] | null {
    return this.teamNames()?.find((t) => t.id === teamId) ? ['/teams', teamId] : null;
  }

  private teamNames(): Team[] | undefined {
    return this.teams.hasValue() ? this.teams.value().content : undefined;
  }

  protected teamName(teamId: string): string {
    return this.teamNames()?.find((t) => t.id === teamId)?.name ?? 'Team';
  }

  protected finishedAt(task: Task): string {
    return task.completedAt ? this.format.format(new Date(task.completedAt)) : '';
  }

  protected filterBy(scope: HistoryScope): void {
    // A new filter starts again at the first page.
    this.navigate({ ...this.query(), scope, page: 0 });
  }

  protected sortBy(event: Event): void {
    // A new sort starts again at the first page.
    this.navigate({ ...this.query(), sort: (event.target as HTMLSelectElement).value, page: 0 });
  }

  protected goTo(page: number): void {
    this.navigate({ ...this.query(), page });
  }

  private navigate(query: HistoryQuery): void {
    void this.router.navigate([], { queryParams: toHistoryUrlParams(query) });
  }
}
