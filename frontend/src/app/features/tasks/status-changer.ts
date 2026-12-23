import { inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Task, TaskStatus } from '../../core/api/api-types';

interface Outcome {
  done(): void;
  /** `message` is `''` when the shell banner already says it. */
  failed(message: string, status: number): void;
}

/** The status buttons on a row: one request per task at a time. Call in a field initializer. */
export function statusChanger() {
  const api = inject(ApiClient);
  const busy = signal<ReadonlySet<string>>(new Set());

  const setBusy = (id: string, on: boolean) =>
    busy.update((ids) => {
      const next = new Set(ids);
      if (on) {
        next.add(id);
      } else {
        next.delete(id);
      }
      return next;
    });

  return {
    /** Ids of tasks with a status change on its way. */
    busy: busy.asReadonly(),
    async change(task: Task, status: TaskStatus, outcome: Outcome): Promise<void> {
      if (busy().has(task.id)) {
        return;
      }
      setBusy(task.id, true);
      try {
        await firstValueFrom(api.patch<Task>(`/api/tasks/${task.id}/status`, { status }));
        outcome.done();
      } catch (caught) {
        const error = caught as ApiError;
        // A lost connection and a 5xx are already in the shell banner.
        const shown = error.status > 0 && error.status < 500;
        outcome.failed(shown ? error.message : '', error.status);
      } finally {
        setBusy(task.id, false);
      }
    },
  };
}
