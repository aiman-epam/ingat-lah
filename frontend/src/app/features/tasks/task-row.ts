import { Component, input } from '@angular/core';
import { Task, TaskPriority } from '../../core/api/api-types';
import { PRIORITY_LABELS } from './task-query';

export const PRIORITY_STYLES: Record<TaskPriority, string> = {
  LOW: 'bg-slate-100 text-slate-700',
  MEDIUM: 'bg-amber-100 text-amber-800',
  HIGH: 'bg-red-100 text-red-800',
};

/** One task in a list: the title and priority, then whatever the page puts inside. */
@Component({
  // On the `li` itself, so the list keeps its items.
  selector: 'li[app-task-row]',
  host: { class: 'flex flex-wrap items-center gap-x-4 gap-y-1 p-3', 'data-testid': 'task' },
  template: `
    <span class="min-w-0 flex-1 font-medium text-slate-900">{{ task().title }}</span>
    <span
      class="rounded px-2 py-0.5 text-xs font-medium"
      [class]="priorityStyles[task().priority]"
      data-testid="priority"
      >{{ priorityLabels[task().priority] }}</span
    >
    <ng-content />
  `,
})
export class TaskRow {
  readonly task = input.required<Task>();

  protected readonly priorityStyles = PRIORITY_STYLES;
  protected readonly priorityLabels = PRIORITY_LABELS;
}
