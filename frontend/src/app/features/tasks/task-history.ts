import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  linkedSignal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { ApiClient } from '../../core/api/api-client';
import { Page, Task } from '../../core/api/api-types';
import { announcement } from '../../shared/announcement';
import { LoadError } from '../../shared/load-error';
import { Pager } from '../../shared/pager';
import { reloadAfterChange } from '../../shared/reload-after-change';
import { statusChanger } from './status-changer';
import {
  HistoryQuery,
  parseHistoryQuery,
  toHistoryApiParams,
  toHistoryUrlParams,
} from './task-query';
import { TaskRow } from './task-row';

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
  imports: [LoadError, Pager, TaskRow],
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
                Nothing finished yet. No pressure. Some pressure.
              </p>
            }
          </section>
        } @else {
          <ul class="divide-y divide-slate-200 rounded border border-slate-200 bg-white">
            @for (task of page.content; track task.id) {
              <li app-task-row [task]="task">
                <span class="basis-full text-sm text-slate-600 sm:basis-auto" data-testid="finished"
                  >Finished {{ finishedAt(task) }}</span
                >
                <button
                  type="button"
                  class="btn-small text-sm"
                  data-testid="reopen"
                  [attr.aria-label]="'Reopen: ' + task.title"
                  [attr.aria-disabled]="busy().has(task.id)"
                  (click)="reopen(task)"
                >
                  Reopen
                </button>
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

  private readonly api = inject(ApiClient);
  private readonly router = inject(Router);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly format = new Intl.DateTimeFormat(undefined, FINISHED_AT);

  protected readonly sortOptions = SORT_OPTIONS;
  protected readonly query = computed(() =>
    parseHistoryQuery({ sort: this.sort(), page: this.page() }),
  );

  protected readonly tasks = rxResource({
    params: () => toHistoryApiParams(this.query()),
    stream: ({ params }) => this.api.get<Page<Task>>('/api/tasks/history', params),
  });
  protected readonly announcement = announcement(this.tasks, 'history');

  /** The last success message and error. A new sort or page clears them. */
  protected readonly notice = linkedSignal({ source: this.query, computation: () => '' });
  protected readonly actionError = linkedSignal({ source: this.query, computation: () => '' });

  private readonly statusChange = statusChanger();
  protected readonly busy = this.statusChange.busy;
  private readonly markStale = reloadAfterChange(this.tasks);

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

  protected finishedAt(task: Task): string {
    return task.completedAt ? this.format.format(new Date(task.completedAt)) : '';
  }

  protected sortBy(event: Event): void {
    // A new sort starts again at the first page.
    this.navigate({ sort: (event.target as HTMLSelectElement).value, page: 0 });
  }

  protected goTo(page: number): void {
    this.navigate({ ...this.query(), page });
  }

  private navigate(query: HistoryQuery): void {
    void this.router.navigate([], { queryParams: toHistoryUrlParams(query) });
  }
}
