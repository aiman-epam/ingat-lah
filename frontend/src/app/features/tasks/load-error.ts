import { Component, computed, input, output } from '@angular/core';
import { ApiError } from '../../core/api/api-types';

/** A list that did not load: what went wrong, and a button to try again. */
@Component({
  selector: 'app-load-error',
  template: `
    <div role="alert" class="rounded border border-red-200 bg-red-50 p-4 text-red-800">
      <p>{{ message() }}</p>
      <button
        type="button"
        class="mt-2 font-medium underline"
        data-testid="retry"
        (click)="retry.emit()"
      >
        Try again
      </button>
    </div>
  `,
})
export class LoadError {
  readonly error = input.required<unknown>();
  readonly retry = output<void>();

  protected readonly message = computed(() => {
    const error = this.error();
    return error instanceof ApiError ? error.message : 'Something went wrong. Try again.';
  });
}
