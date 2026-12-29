import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TaskStatus } from '../../core/api/api-types';
import { STATUSES, STATUS_LABELS } from '../tasks/task-query';

/** One ring made of four arcs. A circle of radius 15.915 is 100 long, so a count's share is its length. */
const RADIUS = 15.915;
const COLORS: Record<TaskStatus, string> = {
  TODO: '#94a3b8',
  IN_PROGRESS: '#3b82f6',
  IN_REVIEW: '#f59e0b',
  DONE: '#16a34a',
};

/**
 * How many tasks a team has in each status, as a donut with the total in the middle and a legend with
 * the numbers, so the colours are never the only way to read it. No chart library: it is four circles.
 */
@Component({
  selector: 'app-status-donut',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex flex-wrap items-center gap-6">
      <svg
        viewBox="0 0 42 42"
        class="h-40 w-40 shrink-0"
        role="img"
        [attr.aria-label]="'Tasks by status, ' + total() + ' in all'"
      >
        <circle cx="21" cy="21" [attr.r]="radius" fill="none" stroke="#e2e8f0" stroke-width="6" />
        @for (arc of arcs(); track arc.status) {
          <circle
            cx="21"
            cy="21"
            [attr.r]="radius"
            fill="none"
            stroke-width="6"
            [attr.stroke]="arc.color"
            [attr.stroke-dasharray]="arc.length + ' ' + (100 - arc.length)"
            [attr.stroke-dashoffset]="arc.offset"
            [attr.data-testid]="'arc-' + arc.status"
          />
        }
        <text
          x="21"
          y="22"
          text-anchor="middle"
          class="fill-slate-900 text-[7px] font-semibold"
          data-testid="total"
        >
          {{ total() }}
        </text>
        <text x="21" y="28" text-anchor="middle" class="fill-slate-600 text-[3px]">tasks</text>
      </svg>
      <ul class="space-y-1 text-sm">
        @for (row of legend(); track row.status) {
          <li class="flex items-center gap-2" [attr.data-testid]="'legend-' + row.status">
            <span
              class="inline-block h-3 w-3 rounded-sm"
              [style.background-color]="row.color"
              aria-hidden="true"
            ></span>
            <span class="text-slate-700">{{ row.label }}</span>
            <span class="font-semibold text-slate-900" data-testid="count">{{ row.count }}</span>
          </li>
        }
      </ul>
    </div>
  `,
})
export class StatusDonut {
  readonly counts = input.required<Record<TaskStatus, number>>();

  protected readonly radius = RADIUS;
  protected readonly total = computed(() =>
    STATUSES.reduce((sum, status) => sum + this.counts()[status], 0),
  );
  protected readonly legend = computed(() =>
    STATUSES.map((status) => ({
      status,
      label: STATUS_LABELS[status],
      color: COLORS[status],
      count: this.counts()[status],
    })),
  );
  /** Each arc starts where the one before it ended, from the top. A status with none has no arc. */
  protected readonly arcs = computed(() => {
    const total = this.total();
    let before = 0;
    return STATUSES.flatMap((status) => {
      const count = this.counts()[status];
      if (total === 0 || count === 0) {
        return [];
      }
      const length = (count / total) * 100;
      const arc = { status, color: COLORS[status], length, offset: 25 - before };
      before += length;
      return [arc];
    });
  });
}
