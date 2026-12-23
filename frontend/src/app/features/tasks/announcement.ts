import { Signal, computed } from '@angular/core';
import { Page, Task } from '../../core/api/api-types';

interface TaskPage {
  error(): unknown;
  isLoading: Signal<boolean>;
  hasValue(): boolean;
  value(): Page<Task> | undefined;
}

/**
 * One short sentence for a screen reader, in place of a live region around the whole list (that
 * reads every row again on each change). An error says nothing here: it has its own alert.
 */
export function announcement(tasks: TaskPage, noun: string): Signal<string> {
  return computed(() => {
    if (tasks.error()) {
      return '';
    }
    const page = tasks.value();
    if (!page) {
      return tasks.isLoading() ? `Loading your ${noun}…` : '';
    }
    if (tasks.isLoading()) {
      return `Loading your ${noun}…`;
    }
    const count = page.totalElements;
    return `${count} ${count === 1 ? 'task' : 'tasks'}, page ${page.page + 1} of ${Math.max(page.totalPages, 1)}`;
  });
}
