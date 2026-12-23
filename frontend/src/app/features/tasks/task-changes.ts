import { Service } from '@angular/core';
import { Subject } from 'rxjs';
import { ApiError } from '../../core/api/api-types';

export interface TaskChange {
  /** The success message, or `''` to only reload the list. */
  message: string;
  /** A failure that no dialog is left to show. */
  error?: string;
  /** The task is no longer in the list. */
  removed?: boolean;
}

/** How the dialogs tell the list under them that a task changed. The list provides it. */
@Service({ autoProvided: false })
export class TaskChanges {
  private readonly subject = new Subject<TaskChange>();
  readonly changes = this.subject.asObservable();

  report(change: TaskChange): void {
    this.subject.next(change);
  }

  /**
   * For a request whose dialog was closed before it failed. A lost connection and a 5xx are left to
   * the shell banner, which nothing covers by now.
   */
  failed(what: string, error: ApiError): void {
    if (error.status > 0 && error.status < 500) {
      this.report({ message: '', error: `${what} ${error.message}` });
    }
  }
}
