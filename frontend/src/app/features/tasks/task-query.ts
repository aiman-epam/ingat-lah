import { TaskPriority, TaskStatus } from '../../core/api/api-types';

export const STATUSES: readonly TaskStatus[] = ['TODO', 'IN_PROGRESS', 'DONE'];
export const PRIORITIES: readonly TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH'];
export const STATUS_LABELS: Record<TaskStatus, string> = {
  TODO: 'To do',
  IN_PROGRESS: 'In progress',
  DONE: 'Done',
};
export const PRIORITY_LABELS: Record<TaskPriority, string> = {
  LOW: 'Low',
  MEDIUM: 'Medium',
  HIGH: 'High',
};

/** The sort fields the API allows (docs/api.md). */
export const SORT_FIELDS = [
  'createdAt',
  'dueDate',
  'completedAt',
  'title',
  'priority',
  'status',
] as const;
export type SortField = (typeof SORT_FIELDS)[number];
export type SortDirection = 'asc' | 'desc';

export const PAGE_SIZE = 20;
/** The default: newest first. It is not written to the URL. */
export const DEFAULT_SORT = 'createdAt,desc';

export interface TaskQuery {
  status: TaskStatus | undefined;
  priority: TaskPriority | undefined;
  /** `field,direction`, always valid. */
  sort: string;
  /** Starts at 0. */
  page: number;
}

/** Reads the raw URL values. Anything unknown falls back to the default, so a hand-edited link never makes a 400. */
export function parseQuery(raw: {
  status?: string;
  priority?: string;
  sort?: string;
  page?: string;
}): TaskQuery {
  return {
    status: STATUSES.find((s) => s === raw.status),
    priority: PRIORITIES.find((p) => p === raw.priority),
    sort: validSort(raw.sort) ? raw.sort : DEFAULT_SORT,
    page: /^\d+$/.test(raw.page ?? '') ? Number(raw.page) : 0,
  };
}

/** The URL query for a state. Defaults are left out, so a clean list has a clean URL. */
export function toUrlParams(query: TaskQuery): Record<string, string | null> {
  return {
    status: query.status ?? null,
    priority: query.priority ?? null,
    sort: query.sort === DEFAULT_SORT ? null : query.sort,
    page: query.page > 0 ? String(query.page) : null,
  };
}

/** The request to `GET /api/tasks`. */
export function toApiParams(query: TaskQuery): Record<string, string | number | undefined> {
  return {
    status: query.status,
    priority: query.priority,
    sort: query.sort,
    page: query.page,
    size: PAGE_SIZE,
  };
}

export function hasFilters(query: TaskQuery): boolean {
  return query.status !== undefined || query.priority !== undefined;
}

function validSort(sort: string | undefined): sort is string {
  if (!sort) {
    return false;
  }
  const [field, direction, ...rest] = sort.split(',');
  return (
    rest.length === 0 &&
    SORT_FIELDS.some((f) => f === field) &&
    (direction === 'asc' || direction === 'desc')
  );
}
