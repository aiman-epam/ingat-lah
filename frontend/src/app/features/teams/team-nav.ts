import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

/** The two views of a team: its dashboard and its board. */
@Component({
  selector: 'app-team-nav',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav aria-label="Team views" class="mt-4 flex gap-2">
      @for (link of links; track link.id) {
        <a
          class="rounded-full border px-3 py-1 text-sm"
          [class]="
            link.id === current()
              ? 'border-blue-700 bg-blue-700 text-white'
              : 'border-slate-300 bg-white text-slate-700 hover:bg-slate-100'
          "
          [routerLink]="link.id === 'board' ? ['/teams', teamId(), 'board'] : ['/teams', teamId()]"
          [attr.aria-current]="link.id === current() ? 'page' : null"
          [attr.data-testid]="'nav-' + link.id"
          >{{ link.label }}</a
        >
      }
    </nav>
  `,
})
export class TeamNav {
  readonly teamId = input.required<string>();
  readonly current = input.required<'dashboard' | 'board'>();

  protected readonly links = [
    { id: 'dashboard', label: 'Dashboard' },
    { id: 'board', label: 'Board' },
  ] as const;
}
