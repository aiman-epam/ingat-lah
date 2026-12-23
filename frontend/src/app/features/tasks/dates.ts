import { Task } from '../../core/api/api-types';

const DAY = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeZone: 'UTC' });

/**
 * A due date (`yyyy-MM-dd`) in the browser's locale. It has no time zone, so it is read as UTC and
 * shown as UTC: the same calendar day everywhere.
 */
export function formatDay(day: string): string {
  return DAY.format(new Date(`${day}T00:00:00Z`));
}

/** Today as `yyyy-MM-dd` in the browser's time zone, to compare with a task's plain due date. */
export function today(): string {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `${now.getFullYear()}-${month}-${day}`;
}

export function isOverdue(task: Task): boolean {
  return task.dueDate !== null && task.status !== 'DONE' && task.dueDate < today();
}
