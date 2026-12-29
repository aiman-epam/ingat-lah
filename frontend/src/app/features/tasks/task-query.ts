import { TaskPriority, TaskStatus } from '../../core/api/api-types';
import { PAGE_SIZE, parsePage } from '../../shared/paging';

export const STATUSES: readonly TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'];
/** What a personal task can be: review needs a team. */
export const PERSONAL_STATUSES = STATUSES.filter((s) => s !== 'IN_REVIEW');
/** What the task page can show: finished tasks are in the history, and review is for teams. */
export const LIST_STATUSES = PERSONAL_STATUSES.filter((s) => s !== 'DONE');
export const PRIORITIES: readonly TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH'];
export const STATUS_LABELS: Record<TaskStatus, string> = {
  TODO: 'To do',
  IN_PROGRESS: 'In progress',
  IN_REVIEW: 'In review',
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
    status: LIST_STATUSES.find((s) => s === raw.status),
    priority: PRIORITIES.find((p) => p === raw.priority),
    sort: validSort(raw.sort, SORT_FIELDS) ? raw.sort : DEFAULT_SORT,
    page: parsePage(raw.page),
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

/** Every finished task has the same status, so the history does not sort by it. */
const HISTORY_SORT_FIELDS = SORT_FIELDS.filter((f) => f !== 'status');
/** The default: last finished first. It is not written to the URL. */
export const HISTORY_DEFAULT_SORT = 'completedAt,desc';

export const HISTORY_SCOPES = ['all', 'personal', 'team'] as const;
export type HistoryScope = (typeof HISTORY_SCOPES)[number];

export interface HistoryQuery {
  /** `field,direction`, always valid. */
  sort: string;
  /** Starts at 0. */
  page: number;
  /** Which finished tasks: `all` is the default. */
  scope: HistoryScope;
}

export function parseHistoryQuery(raw: {
  sort?: string;
  page?: string;
  scope?: string;
}): HistoryQuery {
  return {
    sort: validSort(raw.sort, HISTORY_SORT_FIELDS) ? raw.sort : HISTORY_DEFAULT_SORT,
    page: parsePage(raw.page),
    scope: HISTORY_SCOPES.find((s) => s === raw.scope) ?? 'all',
  };
}

export function toHistoryUrlParams(query: HistoryQuery): Record<string, string | null> {
  return {
    sort: query.sort === HISTORY_DEFAULT_SORT ? null : query.sort,
    page: query.page > 0 ? String(query.page) : null,
    scope: query.scope === 'all' ? null : query.scope,
  };
}

/** The request to `GET /api/tasks/history`. */
export function toHistoryApiParams(query: HistoryQuery): Record<string, string | number> {
  return { sort: query.sort, page: query.page, size: PAGE_SIZE, scope: query.scope };
}

function validSort(sort: string | undefined, fields: readonly SortField[]): sort is string {
  if (!sort) {
    return false;
  }
  const [field, direction, ...rest] = sort.split(',');
  return (
    rest.length === 0 &&
    fields.some((f) => f === field) &&
    (direction === 'asc' || direction === 'desc')
  );
}
