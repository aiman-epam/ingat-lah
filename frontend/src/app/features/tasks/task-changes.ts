import { Service } from '@angular/core';
import { Subject } from 'rxjs';

export interface TaskChange {
  /** The success message, or `''` to only reload the list. */
  message: string;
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
}
