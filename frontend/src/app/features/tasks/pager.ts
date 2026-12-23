import { Component, input, output } from '@angular/core';
import { Page } from '../../core/api/api-types';

/** Previous and next for a page of tasks. The parent loads the page it asks for. */
@Component({
  selector: 'app-pager',
  template: `
    <nav class="mt-4 flex items-center justify-between text-sm" aria-label="Pages">
      <button
        type="button"
        class="rounded border border-slate-300 px-3 py-1 disabled:opacity-50"
        data-testid="prev"
        [disabled]="page().page <= 0"
        (click)="go.emit(page().page - 1)"
      >
        Previous
      </button>
      <span data-testid="page-info"
        >Page {{ page().page + 1 }} of {{ page().totalPages }} ·
        {{ page().totalElements }} tasks</span
      >
      <button
        type="button"
        class="rounded border border-slate-300 px-3 py-1 disabled:opacity-50"
        data-testid="next"
        [disabled]="page().page + 1 >= page().totalPages"
        (click)="go.emit(page().page + 1)"
      >
        Next
      </button>
    </nav>
  `,
})
export class Pager {
  readonly page = input.required<Page<unknown>>();
  readonly go = output<number>();
}
