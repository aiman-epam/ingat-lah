import { Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Task } from '../../core/api/api-types';
import { Connection } from '../../core/api/connection';
import { Modal } from '../../shared/modal';
import { TaskChanges } from './task-changes';

@Component({
  selector: 'app-delete-task',
  imports: [Modal],
  template: `
    <app-modal labelledBy="delete-title" (dismiss)="closed.emit()">
      <h2 id="delete-title" class="text-lg font-semibold">Delete this task?</h2>
      <p class="mt-2 break-words text-slate-700">“{{ task().title }}” will leave {{ place() }}.</p>
      @if (error()) {
        <p class="mt-3 text-sm text-red-700" role="alert">{{ error() }}</p>
      }
      <div class="mt-5 flex justify-end gap-2">
        <button type="button" class="btn-secondary" data-testid="cancel" (click)="closed.emit()">
          Keep it
        </button>
        <button
          type="button"
          class="btn-primary bg-red-700 hover:bg-red-800"
          data-testid="confirm-delete"
          [disabled]="deleting()"
          (click)="confirm()"
        >
          Delete
        </button>
      </div>
    </app-modal>
  `,
})
export class DeleteTask {
  readonly task = input.required<Task>();
  /** Where the task goes from, in the sentence "will leave ...". */
  readonly place = input('your list');
  readonly closed = output<void>();

  private readonly api = inject(ApiClient);
  private readonly connection = inject(Connection);
  private readonly changes = inject(TaskChanges);
  private destroyed = false;
  protected readonly deleting = signal(false);
  protected readonly error = signal('');

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.destroyed = true));
  }

  protected async confirm(): Promise<void> {
    this.deleting.set(true);
    this.error.set('');
    const { id, title } = this.task();
    try {
      await firstValueFrom(this.api.delete<void>(`/api/tasks/${id}`));
    } catch (caught) {
      const error = caught as ApiError;
      // A 404 means it is already gone, which is what was asked for.
      if (error.status !== 404) {
        if (this.destroyed) {
          this.changes.failed(`“${title}” was not deleted.`, error);
          return;
        }
        // The dialog covers the shell banner, so the message is shown here only.
        this.connection.clear();
        this.error.set(error.message);
        this.deleting.set(false);
        return;
      }
    }
    this.changes.report({ message: 'Deleted. We never saw it.', removed: true });
    // Escape may have removed the dialog while the request was running.
    if (!this.destroyed) {
      this.closed.emit();
    }
  }
}
