import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Task } from '../../core/api/api-types';
import { formatDay, isOverdue } from './dates';
import { PRIORITY_LABELS, STATUS_LABELS } from './task-query';

/** What a row used to show beside its title: status, priority, due date and, in the history, the finish time. */
@Component({
  selector: 'app-task-details',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dl class="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1">
      <dt class="text-slate-500">Status</dt>
      <dd data-testid="status">{{ statusLabels[task().status] }}</dd>
      <dt class="text-slate-500">Priority</dt>
      <dd data-testid="priority">{{ priorityLabels[task().priority] }}</dd>
      @if (task().dueDate; as due) {
        <dt class="text-slate-500">Due</dt>
        <dd
          [class]="overdue() ? 'font-semibold text-red-700' : ''"
          [attr.data-overdue]="overdue()"
          data-testid="due"
        >
          {{ overdue() ? 'Overdue: ' : '' }}{{ day(due) }}
        </dd>
      }
      @if (finished()) {
        <dt class="text-slate-500">Finished</dt>
        <dd data-testid="finished">{{ finished() }}</dd>
      }
      @if (team()) {
        <dt class="text-slate-500">Team</dt>
        <dd data-testid="team">
          @if (teamLink(); as link) {
            <a class="text-blue-700 underline" [routerLink]="link" data-testid="team-link">{{
              team()
            }}</a>
          } @else {
            {{ team() }}
          }
        </dd>
      }
    </dl>
  `,
})
export class TaskDetails {
  readonly task = input.required<Task>();
  /** The finish time, already formatted. Only the history has one. */
  readonly finished = input('');
  /** The team's name, for a team task. */
  readonly team = input('');
  /** Where the team's dashboard is. Left out for a team the user is not in, which has none. */
  readonly teamLink = input<readonly string[] | null>(null);

  protected readonly statusLabels = STATUS_LABELS;
  protected readonly priorityLabels = PRIORITY_LABELS;

  protected overdue(): boolean {
    return isOverdue(this.task());
  }

  protected day(date: string): string {
    return formatDay(date);
  }
}
