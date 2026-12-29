// Hand-written to match docs/api.md and Swagger. Optional fields arrive as null, never missing.

export interface ApiEnvelope<T> {
  result: boolean;
  msg: string;
  /** Malaysia time, `yyyy-MM-dd HH:mm:ss`. Not ISO: keep it a string. */
  timestamp: string;
  data: T | null;
}

export interface Page<T> {
  content: T[];
  /** Starts at 0. */
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Every failure of an API call, whatever its cause. `status` is 0 when there was no response. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly fieldErrors: Record<string, string> = {},
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/** `IN_REVIEW` is for team tasks only: the API refuses it on a personal task. */
export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'IN_REVIEW' | 'DONE';
export type TaskPriority = 'LOW' | 'MEDIUM' | 'HIGH';

export interface UserSummary {
  id: string;
  fullName: string;
}

export interface User {
  id: string;
  email: string;
  fullName: string;
  /** UTC instant, ISO-8601. */
  createdAt: string;
}

export interface Task {
  id: string;
  /** Send it back on PUT. A stale one is a 409. */
  version: number;
  title: string;
  description: string | null;
  status: TaskStatus;
  priority: TaskPriority;
  /** A plain date, `yyyy-MM-dd`. */
  dueDate: string | null;
  teamId: string | null;
  owner: UserSummary;
  assignee: UserSummary | null;
  /** UTC instants, ISO-8601. */
  completedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

/** The body of login and refresh. The tokens themselves are only in HttpOnly cookies. */
export interface LoginResult {
  user: User;
  /** Seconds until the access token expires. */
  expiresIn: number;
}

/** `POST /api/tasks`. Leave an optional field out rather than sending it empty. */
export interface CreateTaskRequest {
  title: string;
  description?: string;
  priority: TaskPriority;
  dueDate?: string;
  /** Puts the task on a team's board. You must be a member. Leave it out for a personal task. */
  teamId?: string;
}

/** `PUT /api/tasks/{id}` replaces the fields: a missing description or due date is cleared. */
export interface UpdateTaskRequest extends CreateTaskRequest {
  version: number;
  status: TaskStatus;
}

export type TeamRole = 'LEADER' | 'MEMBER';

export interface Team {
  id: string;
  name: string;
  /** What the team is about, or `null` when nobody wrote one. */
  description: string | null;
  /** Your role in this team. */
  role: TeamRole;
  /** UTC instant, ISO-8601. */
  createdAt: string;
}

/** `POST /api/teams`. */
export interface CreateTeamRequest {
  name: string;
  /** Leave it out rather than send it empty. */
  description?: string;
}

/** `PATCH /api/teams/{id}`. A blank or missing description clears it. */
export interface UpdateTeamRequest {
  description: string;
}

/** `POST /api/teams/{id}/invite`. The token is never shown again. */
export interface Invite {
  token: string;
  /** UTC instant, ISO-8601. */
  expiresAt: string;
}

/** `POST /api/teams/join`. The code from the invite link: only ever in this body, never in a URL. */
export interface JoinTeamRequest {
  token: string;
}

export interface TeamMember {
  user: UserSummary;
  role: TeamRole;
  /** UTC instant, ISO-8601. */
  joinedAt: string;
}

/** `PUT /api/tasks/{id}/assignee`. A current member of the task's team. */
export interface AssignTaskRequest {
  assigneeId: string;
}

export type TaskHistoryAction =
  'CREATED' | 'STATUS_CHANGED' | 'ASSIGNED' | 'UPDATED' | 'COMPLETED' | 'DELETED';

/** One change to a team task. For an assignment the values are user ids. */
export interface TimelineEntry {
  action: TaskHistoryAction;
  /** What changed: `status`, `assignee`, `title`, `description`, `priority` or `dueDate`. Null for CREATED and DELETED. */
  field: string | null;
  oldValue: string | null;
  newValue: string | null;
  changedBy: UserSummary;
  /** UTC instant, ISO-8601. */
  createdAt: string;
}

/** Each measure is null when the API cannot work it out. Null is not zero. */
export interface TimelineDurations {
  timeToStartSeconds: number | null;
  timeToFinishSeconds: number | null;
  leadTimeSeconds: number | null;
  finishedOnTime: boolean | null;
  heldByUserId: string | null;
}

/** `GET /api/tasks/{id}/history`. Entries are oldest first. */
export interface TaskTimeline {
  entries: TimelineEntry[];
  durations: TimelineDurations;
}
