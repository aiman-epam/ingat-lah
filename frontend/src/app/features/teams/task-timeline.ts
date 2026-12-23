import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ApiClient } from '../../core/api/api-client';
import {
  ApiError,
  Page,
  Task,
  TaskPriority,
  TaskStatus,
  TaskTimeline,
  TeamMember,
  TimelineEntry,
} from '../../core/api/api-types';
import { LoadError } from '../../shared/load-error';
import { Modal } from '../../shared/modal';
import { formatDay } from '../tasks/dates';
import { PRIORITY_LABELS, STATUS_LABELS } from '../tasks/task-query';

const WHEN = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const UNITS = [
  ['d', 86_400],
  ['h', 3_600],
  ['min', 60],
] as const;

/** Seconds as the two biggest units, such as "1 d 5 h". The API never sends zero, but a short one reads "under a minute". */
export function formatDuration(seconds: number): string {
  const parts: string[] = [];
  let rest = seconds;
  for (const [unit, size] of UNITS) {
    const count = Math.floor(rest / size);
    if (count > 0) {
      parts.push(`${count} ${unit}`);
      rest -= count * size;
    }
  }
  return parts.length === 0 ? 'under a minute' : parts.slice(0, 2).join(' ');
}

/** A member's name, or a stand-in for someone who is not on the team any more. */
function nameOf(names: Map<string, string>, id: string | null): string {
  return id === null ? 'nobody' : (names.get(id) ?? 'a former member');
}

function statusLabel(value: string | null): string {
  return STATUS_LABELS[value as TaskStatus] ?? value ?? 'nothing';
}

/** One line for an entry, with who did it left to the caller. */
export function describe(entry: TimelineEntry, names: Map<string, string>): string {
  const from = entry.oldValue;
  const to = entry.newValue;
  switch (entry.action) {
    case 'CREATED':
      return 'created the task';
    case 'DELETED':
      return 'deleted the task';
    case 'COMPLETED':
      return `finished it (${statusLabel(from)} to ${statusLabel(to)})`;
    case 'STATUS_CHANGED':
      return `moved it from ${statusLabel(from)} to ${statusLabel(to)}`;
    case 'ASSIGNED':
      return to === null
        ? `left it unassigned (was ${nameOf(names, from)})`
        : `assigned it to ${nameOf(names, to)}`;
    case 'UPDATED':
      switch (entry.field) {
        case 'title':
          return `renamed it from “${from}” to “${to}”`;
        case 'description':
          return 'changed the description';
        case 'priority':
          return `changed the priority from ${PRIORITY_LABELS[from as TaskPriority] ?? from} to ${PRIORITY_LABELS[to as TaskPriority] ?? to}`;
        case 'dueDate':
          return `changed the due date from ${from ? formatDay(from) : 'none'} to ${to ? formatDay(to) : 'none'}`;
        default:
          return `changed ${entry.field}`;
      }
  }
}

/**
 * The timeline of one team task, in a dialog. It asks for the timeline and the members once, when
 * it is opened: the members give names to the user ids of an assignment.
 */
@Component({
  selector: 'app-task-timeline',
  imports: [LoadError, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-modal labelledBy="timeline-title" (dismiss)="closed.emit()">
      <h2 id="timeline-title" class="text-lg font-semibold break-words">
        History: {{ task().title }}
      </h2>

      @if (timeline.error(); as error) {
        <div class="mt-4">
          @if (isMissing(error)) {
            <p role="alert" class="text-sm text-red-700" data-testid="missing">
              This task's history isn't available. It may be deleted.
            </p>
          } @else {
            <app-load-error [error]="error" (retry)="timeline.reload()" />
          }
        </div>
      } @else if (!timeline.hasValue()) {
        <p class="mt-4 text-sm text-slate-600" data-testid="loading">Loading…</p>
      } @else {
        <h3 class="mt-4 text-sm font-semibold text-slate-900">How it went</h3>
        <dl class="mt-2 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm" data-testid="durations">
          @for (row of durationRows(); track row.label) {
            <dt class="text-slate-600">{{ row.label }}</dt>
            <dd class="font-medium text-slate-900" [attr.data-testid]="row.id">{{ row.value }}</dd>
          }
        </dl>

        <h3 class="mt-4 text-sm font-semibold text-slate-900">Changes</h3>
        @if (lines().length === 0) {
          <p class="mt-2 text-sm text-slate-600" data-testid="no-entries">No changes yet.</p>
        } @else {
          <ol
            class="mt-2 max-h-72 space-y-2 overflow-y-auto text-sm"
            tabindex="0"
            aria-label="Changes, oldest first"
            data-testid="entries"
          >
            @for (line of lines(); track $index) {
              <li data-testid="entry">
                <span class="font-medium text-slate-900">{{ line.who }}</span> {{ line.what }}
                <span class="block text-xs text-slate-600">{{ line.when }}</span>
              </li>
            }
          </ol>
        }
      }

      <div class="mt-6 flex justify-end">
        <button type="button" class="btn-secondary" data-testid="close" (click)="closed.emit()">
          Close
        </button>
      </div>
    </app-modal>
  `,
})
export class TaskTimelineDialog {
  readonly task = input.required<Task>();
  readonly closed = output<void>();

  private readonly api = inject(ApiClient);

  protected readonly timeline = rxResource({
    params: () => this.task().id,
    stream: ({ params }) =>
      this.api.get<TaskTimeline>(`/api/tasks/${encodeURIComponent(params)}/history`),
  });
  /** Names only: if this fails, an id shows as a former member and the timeline still reads. */
  private readonly members = rxResource({
    params: () => this.task().teamId,
    stream: ({ params }) =>
      this.api.get<Page<TeamMember>>(`/api/teams/${encodeURIComponent(params!)}/members`, {
        size: 100,
      }),
  });

  private readonly names = computed(
    () =>
      new Map(
        (this.members.hasValue() ? this.members.value().content : []).map((m) => [
          m.user.id,
          m.user.fullName,
        ]),
      ),
  );

  protected readonly lines = computed(() =>
    (this.timeline.hasValue() ? this.timeline.value().entries : []).map((entry) => ({
      who: entry.changedBy.fullName,
      what: describe(entry, this.names()),
      when: WHEN.format(new Date(entry.createdAt)),
    })),
  );

  protected readonly durationRows = computed(() => {
    const d = this.timeline.hasValue() ? this.timeline.value().durations : null;
    const seconds = (value: number | null | undefined) =>
      value == null ? 'Unknown' : formatDuration(value);
    return [
      { id: 'time-to-start', label: 'Time to start', value: seconds(d?.timeToStartSeconds) },
      { id: 'time-to-finish', label: 'Time to finish', value: seconds(d?.timeToFinishSeconds) },
      { id: 'lead-time', label: 'From creation to done', value: seconds(d?.leadTimeSeconds) },
      {
        id: 'on-time',
        label: 'On time',
        value: d?.finishedOnTime == null ? 'Unknown' : d.finishedOnTime ? 'Yes' : 'No',
      },
      {
        id: 'held-by',
        label: 'Held by',
        value: d?.heldByUserId == null ? 'Unknown' : nameOf(this.names(), d.heldByUserId),
      },
    ];
  });

  protected isMissing(error: unknown): boolean {
    return error instanceof ApiError && (error.status === 404 || error.status === 400);
  }
}
