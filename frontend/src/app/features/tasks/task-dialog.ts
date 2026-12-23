import {
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormField, form, submit } from '@angular/forms/signals';
import { ActivatedRoute, Router } from '@angular/router';
import { firstValueFrom, map, tap } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, AssignTaskRequest, Page, Task, TeamMember } from '../../core/api/api-types';
import { Connection } from '../../core/api/connection';
import { FieldErrors } from '../../shared/field-errors';
import { Modal } from '../../shared/modal';
import { mapServerErrors } from '../../shared/server-errors';
import { TaskChanges } from './task-changes';
import { taskSchema, toModel, toRequest, toUpdateRequest } from './task-form';
import {
  PERSONAL_STATUSES,
  PRIORITIES,
  PRIORITY_LABELS,
  STATUSES,
  STATUS_LABELS,
} from './task-query';

const CONFLICT_MESSAGE =
  'It was changed while you were editing. These are the latest values: check them and save again.';
const GONE_MESSAGE = "This task is gone, or it isn't yours.";

/** The pop-out over the list: `/tasks/new` and `/tasks/:id/edit`. */
@Component({
  selector: 'app-task-dialog',
  imports: [FormField, FieldErrors, Modal],
  template: `
    <app-modal labelledBy="task-dialog-title" (dismiss)="close()">
      <h2 id="task-dialog-title" class="text-lg font-semibold">
        {{ id() ? 'Edit task' : 'New task' }}
      </h2>

      @if (problem(); as problem) {
        <p class="mt-4 text-red-700" role="alert" data-testid="problem">{{ problem.message }}</p>
        <div class="mt-5 flex justify-end gap-2">
          @if (problem.retry) {
            <button type="button" class="btn-secondary" data-testid="retry" (click)="task.reload()">
              Try again
            </button>
          }
          <button type="button" class="btn-primary" data-testid="close" (click)="close()">
            Close
          </button>
        </div>
      } @else if (id() && !task.hasValue()) {
        <p class="mt-4 text-slate-600" data-testid="loading">Fetching the task…</p>
        <div class="mt-5 flex justify-end">
          <button type="button" class="btn-secondary" data-testid="close" (click)="close()">
            Cancel
          </button>
        </div>
      } @else {
        <form class="mt-4 space-y-4" novalidate (submit)="onSubmit($event)">
          <!-- What -->
          <div>
            <label class="block text-sm font-medium text-slate-700" for="title">Title</label>
            <input #titleInput id="title" class="field" [formField]="form.title" />
            <app-field-errors [field]="form.title" />
          </div>
          <div>
            <label class="block text-sm font-medium text-slate-700" for="description"
              >Description</label
            >
            <textarea
              id="description"
              rows="3"
              class="field"
              [formField]="form.description"
            ></textarea>
            <app-field-errors [field]="form.description" />
          </div>

          <!-- When and how urgent -->
          <div class="flex flex-wrap gap-4">
            <div class="min-w-32 flex-1">
              <label class="block text-sm font-medium text-slate-700" for="task-priority"
                >Priority</label
              >
              <select id="task-priority" class="field" [formField]="form.priority">
                @for (p of priorities; track p) {
                  <option [value]="p">{{ priorityLabels[p] }}</option>
                }
              </select>
              <app-field-errors [field]="form.priority" />
            </div>
            <div class="min-w-32 flex-1">
              <label class="block text-sm font-medium text-slate-700" for="dueDate">Due date</label>
              <input id="dueDate" type="date" class="field" [formField]="form.dueDate" />
              <app-field-errors [field]="form.dueDate" />
            </div>
            @if (id()) {
              <div class="min-w-32 flex-1">
                <label class="block text-sm font-medium text-slate-700" for="task-status"
                  >Status</label
                >
                <select id="task-status" class="field" [formField]="form.status">
                  @for (s of statuses(); track s) {
                    <option [value]="s">{{ statusLabels[s] }}</option>
                  }
                </select>
                <app-field-errors [field]="form.status" />
              </div>
              @if (task.value()?.teamId) {
                <div class="min-w-32 flex-1">
                  <label class="block text-sm font-medium text-slate-700" for="task-assignee"
                    >Assigned to</label
                  >
                  @if (members.error()) {
                    <p class="mt-1 text-sm text-red-700" role="alert" data-testid="members-error">
                      The team's members did not load.
                    </p>
                    <button
                      type="button"
                      class="mt-1 text-sm font-medium text-blue-700 underline"
                      data-testid="members-retry"
                      (click)="members.reload()"
                    >
                      Try again
                    </button>
                  } @else if (!members.hasValue()) {
                    <p class="mt-1 text-sm text-slate-600" data-testid="members-loading">
                      Loading the members…
                    </p>
                  } @else {
                    <select id="task-assignee" class="field" [formField]="form.assigneeId">
                      @if (!task.value()?.assignee) {
                        <option value="">Unassigned</option>
                      }
                      @for (m of members.value(); track m.user.id) {
                        <option [value]="m.user.id">{{ m.user.fullName }}</option>
                      }
                    </select>
                  }
                  <app-field-errors [field]="form.assigneeId" />
                </div>
              }
            }
          </div>

          @if (formError()) {
            <p class="text-sm text-red-700" role="alert" data-testid="form-error">
              {{ formError() }}
            </p>
          }

          <div class="flex justify-end gap-2">
            <button type="button" class="btn-secondary" data-testid="close" (click)="close()">
              Cancel
            </button>
            <button type="submit" class="btn-primary" [disabled]="submitting() || task.isLoading()">
              {{ id() ? 'Save' : 'Add task' }}
            </button>
          </div>
        </form>
      }
    </app-modal>
  `,
})
export class TaskDialog {
  /** The route parameter. Missing on `/tasks/new`. */
  readonly id = input<string>();

  private readonly api = inject(ApiClient);
  private readonly connection = inject(Connection);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly changes = inject(TaskChanges);
  private destroyed = false;
  /** A new task from a team's board: the board's route has the team. The task list's has none. */
  private readonly boardTeamId = this.route.parent?.snapshot.paramMap.get('teamId') ?? null;

  protected readonly priorities = PRIORITIES;
  protected readonly priorityLabels = PRIORITY_LABELS;
  protected readonly statusLabels = STATUS_LABELS;

  protected readonly task = rxResource({
    params: () => this.id(),
    stream: ({ params }) =>
      // The dialog covers the shell banner, so a failure is shown in the dialog only.
      this.api
        .get<Task>(`/api/tasks/${encodeURIComponent(params)}`)
        .pipe(tap({ error: () => this.connection.clear() })),
  });
  /** Who can be assigned: the members of the task's team. Idle for a personal task. */
  protected readonly members = rxResource({
    params: () => (this.task.hasValue() ? (this.task.value().teamId ?? undefined) : undefined),
    stream: ({ params }) =>
      this.api
        .get<Page<TeamMember>>(`/api/teams/${encodeURIComponent(params)}/members`, { size: 100 })
        .pipe(
          map((page) => page.content),
          // The dialog covers the shell banner, so a failure is shown in the dialog only.
          tap({ error: () => this.connection.clear() }),
        ),
  });

  /** In review is for team tasks only. */
  protected readonly statuses = computed(() =>
    this.task.hasValue() && this.task.value().teamId ? STATUSES : PERSONAL_STATUSES,
  );
  /** Starts again from the server's values whenever the task is loaded again. */
  private readonly model = linkedSignal(() =>
    toModel(this.task.hasValue() ? this.task.value() : undefined),
  );
  protected readonly form = form(this.model, taskSchema);
  protected readonly formError = linkedSignal({ source: this.id, computation: () => '' });
  protected readonly submitting = signal(false);
  /** The task disappeared between loading and saving. */
  private readonly gone = linkedSignal({ source: this.id, computation: () => false });

  /** Why there is no form to show. */
  protected readonly problem = computed(() => {
    const error = this.task.error();
    const status = error instanceof ApiError ? error.status : undefined;
    // A 400 is an id in the URL that is not an id.
    if (this.gone() || status === 404 || status === 400) {
      return { message: GONE_MESSAGE, retry: false };
    }
    return error ? { message: error.message, retry: true } : null;
  });

  private readonly titleInput = viewChild<ElementRef<HTMLInputElement>>('titleInput');

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.destroyed = true));
    // On the edit form the title appears after the dialog opened.
    effect(() => this.titleInput()?.nativeElement.focus());
  }

  protected close(): void {
    // The page the dialog sits on: the task list, or a team's board. Its filters or sort stay.
    void this.router.navigate(['.'], {
      relativeTo: this.route.parent,
      queryParamsHandling: 'preserve',
    });
  }

  protected async onSubmit(event: Event): Promise<void> {
    event.preventDefault();
    this.formError.set('');
    this.submitting.set(true);
    try {
      await submit(this.form, async () => {
        const id = this.id();
        // Read now: the form empties if the dialog is closed while the request is running.
        const title = this.model().title;
        const assigneeId = this.model().assigneeId;
        const loaded = this.task.hasValue() ? this.task.value() : undefined;
        // Only a team task shows the choice, so only there can it differ from what is saved.
        const assign = !!id && assigneeId !== (loaded?.assignee?.id ?? '');
        try {
          await firstValueFrom(
            id
              ? this.api.put<Task>(
                  `/api/tasks/${encodeURIComponent(id)}`,
                  toUpdateRequest(this.model(), this.task.value()!.version),
                )
              : this.api.post<Task>('/api/tasks', {
                  ...toRequest(this.model()),
                  ...(this.boardTeamId && { teamId: this.boardTeamId }),
                }),
          );
        } catch (caught) {
          const error = caught as ApiError;
          if (this.destroyed) {
            this.changes.failed(`“${title}” was not ${id ? 'saved' : 'added'}.`, error);
            return undefined;
          }
          return this.fail(error);
        }
        // Last, and after the save: assigning changes the task's version, so a save after it would
        // be refused as stale.
        if (assign && !(await this.assigned(id!, assigneeId, title))) {
          return undefined;
        }
        this.changes.report({
          message: id ? 'Saved. Much better.' : 'Added. Future you has been told.',
        });
        // Escape may have closed the dialog while the request was running.
        if (!this.destroyed) {
          this.close();
        }
        return undefined;
      });
    } finally {
      this.submitting.set(false);
    }
  }

  /** False when the assignment failed. The save before it went through, and the dialog says so. */
  private async assigned(id: string, assigneeId: string, title: string): Promise<boolean> {
    try {
      const request: AssignTaskRequest = { assigneeId };
      await firstValueFrom(
        this.api.put<Task>(`/api/tasks/${encodeURIComponent(id)}/assignee`, request),
      );
      return true;
    } catch (caught) {
      const error = caught as ApiError;
      this.connection.clear();
      // The save changed the task: whoever shows it has to load it again.
      this.changes.report({ message: '' });
      if (this.destroyed) {
        this.changes.failed(`“${title}” was saved, but the assignee was not changed.`, error);
      } else {
        this.formError.set(`Saved, but the assignee was not changed: ${error.message}`);
        this.task.reload();
      }
      return false;
    }
  }

  private fail(error: ApiError) {
    this.connection.clear();
    if (this.id() && error.status === 409) {
      this.formError.set(CONFLICT_MESSAGE);
      this.task.reload();
      return undefined;
    }
    if (this.id() && error.status === 404) {
      this.gone.set(true);
      this.changes.report({ message: '' });
      return undefined;
    }
    const { errors, unmapped } = mapServerErrors(
      {
        title: this.form.title,
        description: this.form.description,
        priority: this.form.priority,
        dueDate: this.form.dueDate,
        status: this.form.status,
        assigneeId: this.form.assigneeId,
      },
      error.fieldErrors,
    );
    if (unmapped.length > 0) {
      this.formError.set(unmapped.join(' '));
    } else if (errors.length === 0) {
      this.formError.set(error.message);
    }
    return errors;
  }
}
