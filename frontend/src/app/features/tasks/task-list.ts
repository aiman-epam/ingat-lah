import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Page, Task, TaskPriority, TaskStatus } from '../../core/api/api-types';
import { Session } from '../../core/session/session';
import {
  PRIORITIES,
  STATUSES,
  TaskQuery,
  hasFilters,
  parseQuery,
  toApiParams,
  toUrlParams,
} from './task-query';

const STATUS_LABELS: Record<TaskStatus, string> = {
  TODO: 'To do',
  IN_PROGRESS: 'In progress',
  DONE: 'Done',
};
const PRIORITY_LABELS: Record<TaskPriority, string> = {
  LOW: 'Low',
  MEDIUM: 'Medium',
  HIGH: 'High',
};
const PRIORITY_STYLES: Record<TaskPriority, string> = {
  LOW: 'bg-slate-100 text-slate-700',
  MEDIUM: 'bg-amber-100 text-amber-800',
  HIGH: 'bg-red-100 text-red-800',
};
const SORT_OPTIONS = [
  { value: 'createdAt,desc', label: 'Newest first' },
  { value: 'createdAt,asc', label: 'Oldest first' },
  { value: 'dueDate,asc', label: 'Due soonest' },
  { value: 'dueDate,desc', label: 'Due latest' },
  { value: 'priority,desc', label: 'Priority, high first' },
  { value: 'priority,asc', label: 'Priority, low first' },
  { value: 'status,asc', label: 'Status, to do first' },
  { value: 'status,desc', label: 'Status, done first' },
  { value: 'completedAt,desc', label: 'Finished last' },
  { value: 'title,asc', label: 'Title, A to Z' },
  { value: 'title,desc', label: 'Title, Z to A' },
];

/** Today as `yyyy-MM-dd` in the browser's time zone, to compare with a task's plain due date. */
function today(): string {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `${now.getFullYear()}-${month}-${day}`;
}

@Component({
  selector: 'app-task-list',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="text-2xl font-semibold text-slate-900">Your tasks</h1>

    <form class="mt-4 flex flex-wrap items-end gap-3" aria-label="Filter and sort">
      <label class="text-sm text-slate-700">
        Status
        <select
          id="status"
          class="mt-1 block rounded border border-slate-300 px-2 py-1"
          [value]="query().status ?? ''"
          (change)="change({ status: asStatus($event) })"
        >
          <option value="">All</option>
          @for (s of statuses; track s) {
            <option [value]="s" [selected]="s === query().status">{{ statusLabels[s] }}</option>
          }
        </select>
      </label>
      <label class="text-sm text-slate-700">
        Priority
        <select
          id="priority"
          class="mt-1 block rounded border border-slate-300 px-2 py-1"
          [value]="query().priority ?? ''"
          (change)="change({ priority: asPriority($event) })"
        >
          <option value="">All</option>
          @for (p of priorities; track p) {
            <option [value]="p" [selected]="p === query().priority">{{ priorityLabels[p] }}</option>
          }
        </select>
      </label>
      <label class="text-sm text-slate-700">
        Sort
        <select
          id="sort"
          class="mt-1 block rounded border border-slate-300 px-2 py-1"
          (change)="change({ sort: value($event) })"
        >
          @for (o of sortOptions; track o.value) {
            <option [value]="o.value" [selected]="o.value === query().sort">{{ o.label }}</option>
          }
        </select>
      </label>
    </form>

    <div class="mt-6" aria-live="polite">
      @if (tasks.error(); as error) {
        <div role="alert" class="rounded border border-red-200 bg-red-50 p-4 text-red-800">
          <p>{{ messageOf(error) }}</p>
          <button
            type="button"
            class="mt-2 font-medium underline"
            data-testid="retry"
            (click)="tasks.reload()"
          >
            Try again
          </button>
        </div>
      } @else if (tasks.isLoading() && !tasks.hasValue()) {
        <p class="text-slate-600" data-testid="loading">Loading your tasks…</p>
      } @else if (tasks.value(); as page) {
        @if (page.content.length === 0) {
          <section class="py-12 text-center" data-testid="empty">
            <p class="text-xl font-semibold text-slate-900">Nothing here. Suspicious.</p>
            @if (page.totalElements > 0) {
              <p class="mt-2 text-slate-600">This page is past the end of the list.</p>
              <button
                type="button"
                class="mt-4 font-medium text-blue-700 underline"
                data-testid="first-page"
                (click)="goTo(0)"
              >
                Back to the first page
              </button>
            } @else if (filtered()) {
              <p class="mt-2 text-slate-600">No tasks match these filters.</p>
              <button
                type="button"
                class="mt-4 font-medium text-blue-700 underline"
                data-testid="clear"
                (click)="clearFilters()"
              >
                Clear the filters
              </button>
            } @else {
              <p class="mt-2 text-slate-600">No tasks yet. Enjoy it while it lasts.</p>
            }
          </section>
        } @else {
          <ul class="divide-y divide-slate-200 rounded border border-slate-200 bg-white">
            @for (task of page.content; track task.id) {
              <li class="flex flex-wrap items-center gap-x-4 gap-y-1 p-3" data-testid="task">
                <span class="min-w-0 flex-1 font-medium text-slate-900">{{ task.title }}</span>
                <span
                  class="rounded px-2 py-0.5 text-xs font-medium"
                  [class]="priorityStyles[task.priority]"
                  data-testid="priority"
                  >{{ priorityLabels[task.priority] }}</span
                >
                <span class="text-sm text-slate-700" data-testid="status">{{
                  statusLabels[task.status]
                }}</span>
                @if (task.dueDate) {
                  <span
                    class="text-sm"
                    [class]="isOverdue(task) ? 'font-semibold text-red-700' : 'text-slate-600'"
                    [attr.data-overdue]="isOverdue(task)"
                    data-testid="due"
                    >{{ isOverdue(task) ? 'Overdue: ' : 'Due '
                    }}{{ task.dueDate | date: 'mediumDate' }}</span
                  >
                }
                @if (showOwner(task)) {
                  <span class="text-sm text-slate-600" data-testid="owner"
                    >Owner: {{ task.owner.fullName }}</span
                  >
                }
                @if (task.assignee && showAssignee(task)) {
                  <span class="text-sm text-slate-600" data-testid="assignee"
                    >Assigned to: {{ task.assignee.fullName }}</span
                  >
                }
              </li>
            }
          </ul>

          <nav class="mt-4 flex items-center justify-between text-sm" aria-label="Pages">
            <button
              type="button"
              class="rounded border border-slate-300 px-3 py-1 disabled:opacity-50"
              data-testid="prev"
              [disabled]="page.page <= 0"
              (click)="goTo(page.page - 1)"
            >
              Previous
            </button>
            <span data-testid="page-info"
              >Page {{ page.page + 1 }} of {{ page.totalPages }} ·
              {{ page.totalElements }} tasks</span
            >
            <button
              type="button"
              class="rounded border border-slate-300 px-3 py-1 disabled:opacity-50"
              data-testid="next"
              [disabled]="page.page + 1 >= page.totalPages"
              (click)="goTo(page.page + 1)"
            >
              Next
            </button>
          </nav>
        }
      }
    </div>
  `,
})
export class TaskList {
  // Router input binding fills these from the URL query.
  readonly status = input<string>();
  readonly priority = input<string>();
  readonly sort = input<string>();
  readonly page = input<string>();

  private readonly api = inject(ApiClient);
  private readonly router = inject(Router);
  private readonly session = inject(Session);

  protected readonly statuses = STATUSES;
  protected readonly priorities = PRIORITIES;
  protected readonly sortOptions = SORT_OPTIONS;
  protected readonly statusLabels = STATUS_LABELS;
  protected readonly priorityLabels = PRIORITY_LABELS;
  protected readonly priorityStyles = PRIORITY_STYLES;

  protected readonly query = computed(() =>
    parseQuery({
      status: this.status(),
      priority: this.priority(),
      sort: this.sort(),
      page: this.page(),
    }),
  );
  protected readonly filtered = computed(() => hasFilters(this.query()));

  protected readonly tasks = rxResource({
    params: () => toApiParams(this.query()),
    stream: ({ params }) => this.api.get<Page<Task>>('/api/tasks', params),
  });

  protected change(patch: Partial<TaskQuery>): void {
    // A new filter or sort starts again at the first page.
    this.navigate({ ...this.query(), ...patch, page: 0 });
  }

  protected goTo(page: number): void {
    this.navigate({ ...this.query(), page });
  }

  protected clearFilters(): void {
    this.navigate({ ...this.query(), status: undefined, priority: undefined, page: 0 });
  }

  protected value(event: Event): string {
    return (event.target as HTMLSelectElement).value;
  }

  protected asStatus(event: Event): TaskStatus | undefined {
    return STATUSES.find((s) => s === this.value(event));
  }

  protected asPriority(event: Event): TaskPriority | undefined {
    return PRIORITIES.find((p) => p === this.value(event));
  }

  protected messageOf(error: unknown): string {
    return error instanceof ApiError ? error.message : 'Something went wrong. Try again.';
  }

  protected isOverdue(task: Task): boolean {
    return task.dueDate !== null && task.status !== 'DONE' && task.dueDate < today();
  }

  protected showOwner(task: Task): boolean {
    return task.owner.id !== this.session.user()?.id;
  }

  protected showAssignee(task: Task): boolean {
    return task.assignee !== null && task.assignee.id !== this.session.user()?.id;
  }

  private navigate(query: TaskQuery): void {
    void this.router.navigate([], { queryParams: toUrlParams(query) });
  }
}
