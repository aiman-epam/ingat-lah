import { Component, input } from '@angular/core';
import { Task, TaskPriority } from '../../core/api/api-types';

export const PRIORITY_STYLES: Record<TaskPriority, string> = {
  LOW: 'bg-slate-100 text-slate-700',
  MEDIUM: 'bg-amber-100 text-amber-800',
  HIGH: 'bg-red-100 text-red-800',
};

/** One task in a list: the title, then whatever the page puts inside (its icons). */
@Component({
  // On the `li` itself, so the list keeps its items.
  selector: 'li[app-task-row]',
  host: { class: 'flex items-center gap-2 p-3', 'data-testid': 'task' },
  template: `
    <span class="min-w-0 flex-1 break-words font-medium text-slate-900">{{ task().title }}</span>
    <ng-content />
  `,
})
export class TaskRow {
  readonly task = input.required<Task>();
}
