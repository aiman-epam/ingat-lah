import {
  ChangeDetectionStrategy,
  Component,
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
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink, RouterOutlet } from '@angular/router';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Page, Task, TaskPriority, TaskStatus } from '../../core/api/api-types';
import { announcement } from '../../shared/announcement';
import { isOverdue } from './dates';
import {
  PRIORITIES,
  PRIORITY_LABELS,
  LIST_STATUSES,
  STATUS_LABELS,
  TaskQuery,
  hasFilters,
  parseQuery,
  toApiParams,
  toUrlParams,
} from './task-query';
import { DeleteTask } from './delete-task';
import { LoadError } from '../../shared/load-error';
import { Pager } from '../../shared/pager';
import { reloadAfterChange } from '../../shared/reload-after-change';
import { statusChanger } from './status-changer';
import { TaskChange, TaskChanges } from './task-changes';
import { TaskDetails } from './task-details';
import { TaskRow } from './task-row';
import { RowPopover } from '../../shared/row-popover';

interface QuickAction {
  /** The `data-testid` of its button. */
  id: string;
  label: string;
  status: TaskStatus;
  message: string;
}
const DONE_ACTION: QuickAction = {
  id: 'done',
  label: 'Done',
  status: 'DONE',
  message: 'Done! One less thing for the 2 MB brain.',
};
/** The page shows personal tasks that are not done, so there is no review and no reopen here. */
const QUICK_ACTIONS: Record<TaskStatus, readonly QuickAction[]> = {
  TODO: [
    {
      id: 'start',
      label: 'Start',
      status: 'IN_PROGRESS',
      message: "Off you go. It's in progress.",
    },
    DONE_ACTION,
  ],
  IN_PROGRESS: [DONE_ACTION],
  IN_REVIEW: [],
  DONE: [],
};
const SORT_OPTIONS = [
  { value: 'createdAt,desc', label: 'Newest first' },
  { value: 'createdAt,asc', label: 'Oldest first' },
  { value: 'dueDate,asc', label: 'Due soonest' },
  { value: 'dueDate,desc', label: 'Due latest' },
  { value: 'priority,desc', label: 'Priority, high first' },
  { value: 'priority,asc', label: 'Priority, low first' },
  { value: 'status,asc', label: 'Status, to do first' },
  { value: 'status,desc', label: 'Status, in progress first' },
  { value: 'title,asc', label: 'Title, A to Z' },
  { value: 'title,desc', label: 'Title, Z to A' },
];

@Component({
  selector: 'app-task-list',
  imports: [
    RouterLink,
    RouterOutlet,
    DeleteTask,
    LoadError,
    Pager,
    RowPopover,
    TaskDetails,
    TaskRow,
  ],
  providers: [TaskChanges],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h1 #heading tabindex="-1" class="text-2xl font-semibold text-slate-900">Your tasks</h1>
      <a
        routerLink="/tasks/new"
        queryParamsHandling="preserve"
        class="btn-primary"
        data-testid="new"
        >New task</a
      >
    </div>

    <p role="status" class="mt-3 text-sm font-medium text-green-800" data-testid="notice">
      {{ notice() }}
    </p>
    @if (actionError()) {
      <p role="alert" class="mt-3 text-sm text-red-700" data-testid="action-error">
        {{ actionError() }}
      </p>
    }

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

    <p class="sr-only" aria-live="polite" data-testid="announce">{{ announcement() }}</p>
    <div class="mt-6">
      @if (tasks.error(); as error) {
        <app-load-error [error]="error" (retry)="tasks.reload()" />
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
              <li app-task-row [task]="task">
                <app-row-popover [label]="'Details: ' + task.title" [dot]="isOverdue(task)">
                  <app-task-details [task]="task" />
                </app-row-popover>
                <app-row-popover [label]="'Actions: ' + task.title" kind="menu">
                  @for (action of actionsFor(task); track action.id) {
                    <button
                      type="button"
                      class="btn-small text-left"
                      role="menuitem"
                      [attr.data-testid]="action.id"
                      [attr.aria-label]="action.label + ': ' + task.title"
                      [attr.aria-disabled]="busy().has(task.id)"
                      (click)="setStatus(task, action)"
                    >
                      {{ action.label }}
                    </button>
                  }
                  <a
                    class="btn-small"
                    role="menuitem"
                    [routerLink]="['/tasks', task.id, 'edit']"
                    queryParamsHandling="preserve"
                    [attr.aria-label]="'Edit: ' + task.title"
                    data-testid="edit"
                    >Edit</a
                  >
                  <button
                    type="button"
                    class="btn-small text-left text-red-700"
                    role="menuitem"
                    [attr.aria-label]="'Delete: ' + task.title"
                    data-testid="delete"
                    (click)="askToDelete(task)"
                  >
                    Delete
                  </button>
                </app-row-popover>
              </li>
            }
          </ul>

          <app-pager [page]="page" (go)="goTo($event)" />
        }
      }
    </div>

    @if (deleting(); as task) {
      <app-delete-task [task]="task" (closed)="deleting.set(null)" />
    }
    <router-outlet />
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
  private readonly injector = inject(Injector);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  protected readonly statuses = LIST_STATUSES;
  protected readonly priorities = PRIORITIES;
  protected readonly sortOptions = SORT_OPTIONS;
  protected readonly statusLabels = STATUS_LABELS;
  protected readonly priorityLabels = PRIORITY_LABELS;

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
  protected readonly announcement = announcement(this.tasks, 'tasks');

  /** The last success message and error. A new filter, sort or page clears them. */
  protected readonly notice = linkedSignal({ source: this.query, computation: () => '' });
  protected readonly actionError = linkedSignal({ source: this.query, computation: () => '' });
  private readonly statusChange = statusChanger();
  protected readonly busy = this.statusChange.busy;
  protected readonly deleting = signal<Task | null>(null);
  private readonly markStale = reloadAfterChange(this.tasks);

  constructor() {
    inject(TaskChanges)
      .changes.pipe(takeUntilDestroyed())
      .subscribe((change) => this.changed(change));
  }

  protected setStatus(task: Task, action: QuickAction): void {
    if (this.busy().has(task.id)) {
      return;
    }
    this.notice.set('');
    this.actionError.set('');
    void this.statusChange.change(task, action.status, {
      done: () => this.changed({ message: action.message }),
      failed: (message, status) => {
        this.actionError.set(message);
        if (status === 404) {
          this.markStale();
        }
      },
    });
  }

  protected askToDelete(task: Task): void {
    this.notice.set('');
    this.actionError.set('');
    this.deleting.set(task);
  }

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
    return LIST_STATUSES.find((s) => s === this.value(event));
  }

  protected asPriority(event: Event): TaskPriority | undefined {
    return PRIORITIES.find((p) => p === this.value(event));
  }

  protected actionsFor(task: Task): readonly QuickAction[] {
    return QUICK_ACTIONS[task.status];
  }

  protected isOverdue(task: Task): boolean {
    return isOverdue(task);
  }

  private changed(change: TaskChange): void {
    this.notice.set(change.message);
    this.actionError.set(change.error ?? '');
    this.markStale();
    if (change.removed) {
      // The row and its Delete button are about to go, so focus moves to the heading. After the
      // render, because the closing dialog first gives focus back to that button.
      afterNextRender(() => this.heading().nativeElement.focus(), { injector: this.injector });
    }
  }

  private navigate(query: TaskQuery): void {
    void this.router.navigate([], { queryParams: toUrlParams(query) });
  }
}
