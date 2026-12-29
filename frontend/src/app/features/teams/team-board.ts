import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  Signal,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink, RouterOutlet } from '@angular/router';
import { forkJoin, map } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Page, Task, TaskStatus, Team } from '../../core/api/api-types';
import { LoadError } from '../../shared/load-error';
import { reloadAfterChange } from '../../shared/reload-after-change';
import { isOverdue, formatDay } from '../tasks/dates';
import { DeleteTask } from '../tasks/delete-task';
import { Session } from '../../core/session/session';
import { statusChanger } from '../tasks/status-changer';
import { TaskChange, TaskChanges } from '../tasks/task-changes';
import { PRIORITY_LABELS, STATUSES, STATUS_LABELS } from '../tasks/task-query';
import { PRIORITY_STYLES } from '../tasks/task-row';
import { TaskTimelineDialog } from './task-timeline';
import { TeamNav } from './team-nav';

/** A column asks for this many tasks at a time. The API allows 100 at most. */
const COLUMN_SIZE = 100;
const DEFAULT_SORT = 'priority,desc';
const SORT_OPTIONS = [
  { value: DEFAULT_SORT, label: 'Priority, high first' },
  { value: 'dueDate,asc', label: 'Due soonest' },
];
interface ColumnTasks {
  tasks: Task[];
  total: number;
}

/**
 * One column: the tasks of one status. Show more adds a page, and every loaded page is asked for
 * again on a reload, since a move shifts what is on each page. Call in a field initializer.
 */
function boardColumn(status: TaskStatus, teamId: Signal<string>, sort: Signal<string>) {
  const api = inject(ApiClient);
  const pages = signal(1);
  const tasks = rxResource({
    params: () => ({ teamId: teamId(), sort: sort(), pages: pages() }),
    stream: ({ params }) =>
      forkJoin(
        Array.from({ length: params.pages }, (_, page) =>
          api.get<Page<Task>>('/api/tasks', {
            teamId: params.teamId,
            status,
            sort: params.sort,
            page,
            size: COLUMN_SIZE,
          }),
        ),
      ).pipe(
        map((all): ColumnTasks => ({
          tasks: all.flatMap((page) => page.content),
          total: all[all.length - 1].totalElements,
        })),
      ),
  });
  return { status, pages, tasks, markStale: reloadAfterChange(tasks) };
}

@Component({
  selector: 'app-team-board',
  imports: [DeleteTask, LoadError, RouterLink, RouterOutlet, TaskTimelineDialog, TeamNav],
  // The dialogs on top of the board tell it a task changed.
  providers: [TaskChanges],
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
      <app-team-nav [teamId]="teamId()" current="board" />
      <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
        <h1
          tabindex="-1"
          class="text-2xl font-semibold break-words text-slate-900"
          data-testid="team-name"
        >
          {{ team.name }}
        </h1>
        <div class="flex flex-wrap items-end gap-3">
          <a routerLink="new" queryParamsHandling="preserve" class="btn-primary" data-testid="new"
            >New task</a
          >
          <label class="text-sm text-slate-700">
            Sort
            <select
              id="sort"
              class="mt-1 block rounded border border-slate-300 px-2 py-1"
              (change)="sortBy($event)"
            >
              @for (o of sortOptions; track o.value) {
                <option [value]="o.value" [selected]="o.value === sortValue()">
                  {{ o.label }}
                </option>
              }
            </select>
          </label>
        </div>
      </div>

      <p role="status" class="mt-3 text-sm font-medium text-green-800" data-testid="notice">
        {{ notice() }}
      </p>
      @if (actionError()) {
        <p role="alert" class="mt-3 text-sm text-red-700" data-testid="action-error">
          {{ actionError() }}
        </p>
      }

      <div class="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        @for (col of columns; track col.status) {
          <section
            class="rounded border bg-slate-50 p-3"
            [class]="
              dropTarget() === col.status ? 'border-blue-500 bg-blue-50' : 'border-slate-200'
            "
            [attr.aria-labelledby]="'column-' + col.status"
            [attr.data-testid]="'column-' + col.status"
            (dragover)="dragOver($event, col.status)"
            (dragleave)="dragLeave($event, col.status)"
            (drop)="drop($event, col.status)"
          >
            <h2
              [id]="'column-' + col.status"
              tabindex="-1"
              class="font-semibold text-slate-900"
              data-testid="column-title"
            >
              {{ statusLabels[col.status] }}
              <span class="font-normal text-slate-600" data-testid="count"
                >({{ col.tasks.hasValue() ? col.tasks.value().total : 0 }})</span
              >
            </h2>

            @if (col.tasks.error(); as error) {
              <div class="mt-3">
                <app-load-error [error]="error" (retry)="col.tasks.reload()" />
              </div>
            } @else if (!col.tasks.hasValue()) {
              <p class="mt-3 text-sm text-slate-600" data-testid="loading">Loading…</p>
            } @else {
              @if (col.tasks.value()!.tasks.length === 0) {
                <p class="mt-3 text-sm text-slate-600" data-testid="empty">Nothing here yet.</p>
              } @else {
                <ul class="mt-3 space-y-3">
                  @for (task of col.tasks.value()!.tasks; track task.id) {
                    <li
                      class="rounded border border-slate-200 bg-white p-3 shadow-sm"
                      draggable="true"
                      data-testid="card"
                      (dragstart)="dragStart($event, task)"
                      (dragend)="dragEnd()"
                    >
                      <div class="flex items-start gap-2">
                        <p
                          class="min-w-0 flex-1 font-medium break-words text-slate-900"
                          data-testid="title"
                        >
                          {{ task.title }}
                        </p>
                        <div class="flex shrink-0 gap-1">
                          <button
                            type="button"
                            class="btn-icon"
                            data-testid="history"
                            [attr.aria-label]="'History: ' + task.title"
                            (click)="timelineOf.set(task)"
                          >
                            <svg
                              aria-hidden="true"
                              viewBox="0 0 20 20"
                              class="size-4"
                              fill="none"
                              stroke="currentColor"
                              stroke-width="1.6"
                              stroke-linecap="round"
                            >
                              <circle cx="10" cy="10" r="7.5" />
                              <path d="M10 5.5V10l3 2" />
                            </svg>
                          </button>
                          <a
                            class="btn-icon"
                            data-testid="edit"
                            queryParamsHandling="preserve"
                            [routerLink]="[task.id, 'edit']"
                            [attr.aria-label]="'Edit: ' + task.title"
                          >
                            <svg
                              aria-hidden="true"
                              viewBox="0 0 20 20"
                              class="size-4"
                              fill="currentColor"
                            >
                              <path
                                d="M13.6 2.6a2 2 0 0 1 2.8 2.8l-9 9-3.9 1 1-3.9 9.1-8.9Zm-1.4 3.2-6.4 6.3-.5 1.9 1.9-.5 6.3-6.4-1.3-1.3Z"
                              />
                            </svg>
                          </a>
                          @if (canDelete(task)) {
                            <button
                              type="button"
                              class="btn-icon text-red-700"
                              data-testid="delete"
                              [attr.aria-label]="'Delete: ' + task.title"
                              (click)="askToDelete(task)"
                            >
                              <svg
                                aria-hidden="true"
                                viewBox="0 0 20 20"
                                class="size-4"
                                fill="none"
                                stroke="currentColor"
                                stroke-width="1.6"
                                stroke-linecap="round"
                                stroke-linejoin="round"
                              >
                                <path d="M4 6h12M8 6V4h4v2M6 6l.7 10h6.6L14 6M8.5 9v4M11.5 9v4" />
                              </svg>
                            </button>
                          }
                        </div>
                      </div>
                      <p class="mt-2 flex flex-wrap items-center gap-2 text-xs">
                        <span
                          class="rounded px-2 py-0.5 font-medium"
                          [class]="priorityStyles[task.priority]"
                          data-testid="priority"
                          >{{ priorityLabels[task.priority] }}</span
                        >
                        @if (task.dueDate) {
                          <span
                            [class]="
                              isOverdue(task) ? 'font-semibold text-red-700' : 'text-slate-600'
                            "
                            [attr.data-overdue]="isOverdue(task)"
                            data-testid="due"
                            >{{ isOverdue(task) ? 'Overdue: ' : 'Due '
                            }}{{ day(task.dueDate) }}</span
                          >
                        }
                      </p>
                      <p class="mt-2 text-sm text-slate-600" data-testid="assignee">
                        {{ task.assignee ? task.assignee.fullName : 'Unassigned' }}
                      </p>
                      <div class="mt-3 flex items-center justify-between gap-1">
                        <button
                          type="button"
                          class="btn-small"
                          data-testid="move-back"
                          [disabled]="!neighbour(task, -1)"
                          [attr.aria-label]="moveLabel(task, -1)"
                          [attr.aria-disabled]="busy().has(task.id)"
                          (click)="step(task, -1)"
                        >
                          <span aria-hidden="true">&lt;</span>
                        </button>
                        <button
                          type="button"
                          class="btn-small"
                          data-testid="move-forward"
                          [disabled]="!neighbour(task, 1)"
                          [attr.aria-label]="moveLabel(task, 1)"
                          [attr.aria-disabled]="busy().has(task.id)"
                          (click)="step(task, 1)"
                        >
                          <span aria-hidden="true">&gt;</span>
                        </button>
                      </div>
                    </li>
                  }
                </ul>
                @if (col.tasks.value()!.tasks.length < col.tasks.value()!.total) {
                  <button
                    type="button"
                    class="mt-3 text-sm font-medium text-blue-700 underline"
                    data-testid="more"
                    [attr.aria-label]="'Show more: ' + statusLabels[col.status]"
                    (click)="col.pages.update((n) => n + 1)"
                  >
                    Show more
                  </button>
                }
              }
            }
          </section>
        }
      </div>
    } @else {
      <p class="mt-4 text-slate-600" data-testid="loading-team">Loading the board…</p>
    }
    @if (deleting(); as task) {
      <app-delete-task [task]="task" place="the team board" (closed)="deleting.set(null)" />
    }
    @if (timelineOf(); as task) {
      <app-task-timeline [task]="task" (closed)="timelineOf.set(null)" />
    }
    <router-outlet />
  `,
})
export class TeamBoard {
  // Router input binding fills these from the URL.
  readonly teamId = input.required<string>();
  readonly sort = input<string>();

  private readonly api = inject(ApiClient);
  private readonly router = inject(Router);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly session = inject(Session);

  protected readonly sortOptions = SORT_OPTIONS;
  protected readonly statusLabels = STATUS_LABELS;
  protected readonly priorityLabels = PRIORITY_LABELS;
  protected readonly priorityStyles = PRIORITY_STYLES;
  protected readonly isOverdue = isOverdue;
  protected readonly day = formatDay;

  /** Anything the API would not sort by is the default, so a hand-edited link never makes a 400. */
  protected readonly sortValue = computed(() =>
    SORT_OPTIONS.some((o) => o.value === this.sort()) ? this.sort()! : DEFAULT_SORT,
  );

  protected readonly team = rxResource({
    params: () => this.teamId(),
    stream: ({ params }) => this.api.get<Team>(`/api/teams/${encodeURIComponent(params)}`),
  });
  protected readonly columns = STATUSES.map((status) =>
    boardColumn(status, this.teamId, this.sortValue),
  );
  private readonly column = Object.fromEntries(this.columns.map((c) => [c.status, c])) as Record<
    TaskStatus,
    (typeof this.columns)[number]
  >;

  /** The last success message and error. Another team or sort clears them. */
  private readonly view = computed(() => `${this.teamId()} ${this.sortValue()}`);
  protected readonly notice = linkedSignal({ source: this.view, computation: () => '' });
  protected readonly actionError = linkedSignal({ source: this.view, computation: () => '' });

  private readonly statusChange = statusChanger();

  constructor() {
    inject(TaskChanges)
      .changes.pipe(takeUntilDestroyed())
      .subscribe((change) => this.changed(change));
  }
  protected readonly busy = this.statusChange.busy;

  /** The card whose timeline is open. It is fetched when this is set, never with the board. */
  protected readonly timelineOf = signal<Task | null>(null);
  /** The card whose delete confirmation is open. */
  protected readonly deleting = signal<Task | null>(null);

  private readonly dragging = signal<Task | null>(null);
  protected readonly dropTarget = signal<TaskStatus | null>(null);

  /** A dialog saved, or failed after it was closed. Any column may have a new card, or lost one. */
  private changed(change: TaskChange): void {
    this.notice.set(change.message);
    this.actionError.set(change.error ?? '');
    for (const column of this.columns) {
      column.markStale();
    }
    if (change.removed) {
      // The card and its trash button are about to go, so focus moves to the heading.
      afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>('h1')?.focus(), {
        injector: this.injector,
      });
    }
  }

  protected isGone(error: unknown): boolean {
    // A 400 is an id in the URL that is not an id.
    return error instanceof ApiError && (error.status === 404 || error.status === 400);
  }

  protected sortBy(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    void this.router.navigate([], { queryParams: { sort: value === DEFAULT_SORT ? null : value } });
  }

  /** The column next to the task's, or `undefined` at the end of the row. */
  protected neighbour(task: Task, step: -1 | 1): TaskStatus | undefined {
    return STATUSES[STATUSES.indexOf(task.status) + step];
  }

  protected moveLabel(task: Task, step: -1 | 1): string {
    const to = this.neighbour(task, step);
    return to ? `Move “${task.title}” to ${STATUS_LABELS[to]}` : `Move “${task.title}”`;
  }

  protected step(task: Task, step: -1 | 1): void {
    const to = this.neighbour(task, step);
    if (to && !this.busy().has(task.id)) {
      this.move(task, to);
    }
  }

  /** The owner and the leader may delete. The API says 403 to anyone else, and the dialog shows it. */
  protected canDelete(task: Task): boolean {
    return this.team.value()?.role === 'LEADER' || task.owner.id === this.session.user()?.id;
  }

  protected askToDelete(task: Task): void {
    this.notice.set('');
    this.actionError.set('');
    this.deleting.set(task);
  }

  protected dragStart(event: DragEvent, task: Task): void {
    // Firefox starts no drag without data.
    event.dataTransfer?.setData('text/plain', task.id);
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'move';
    }
    this.dragging.set(task);
  }

  protected dragEnd(): void {
    this.dragging.set(null);
    this.dropTarget.set(null);
  }

  protected dragOver(event: DragEvent, status: TaskStatus): void {
    const task = this.dragging();
    // Cancelling the event is what makes the column a place to drop.
    if (task && task.status !== status) {
      event.preventDefault();
      this.dropTarget.set(status);
    }
  }

  protected dragLeave(event: DragEvent, status: TaskStatus): void {
    // Entering a card inside the column also fires it: only leaving the column counts.
    const column = event.currentTarget as HTMLElement;
    if (this.dropTarget() === status && !column.contains(event.relatedTarget as Node | null)) {
      this.dropTarget.set(null);
    }
  }

  protected drop(event: DragEvent, status: TaskStatus): void {
    event.preventDefault();
    const task = this.dragging();
    this.dragEnd();
    if (task) {
      this.move(task, status);
    }
  }

  private move(task: Task, to: TaskStatus): void {
    if (task.status === to) {
      return;
    }
    this.notice.set('');
    this.actionError.set('');
    void this.statusChange.change(task, to, {
      done: () => {
        this.notice.set(`Moved “${task.title}” to ${STATUS_LABELS[to]}.`);
        this.column[task.status].markStale();
        this.column[to].markStale();
        // The card, and the button that was pressed, are about to move: focus goes to the column.
        afterNextRender(
          () => this.host.nativeElement.querySelector<HTMLElement>(`#column-${to}`)?.focus(),
          { injector: this.injector },
        );
      },
      failed: (message, status) => {
        this.actionError.set(message);
        // The task is gone, or no longer on this board: show what is true now.
        if (status === 404) {
          this.column[task.status].markStale();
        }
      },
    });
  }
}
