import { Component, computed, inject } from '@angular/core';
import { Connection, OFFLINE_MESSAGE, SERVER_MESSAGE } from '../api/connection';

@Component({
  selector: 'app-error-banner',
  template: `
    @if (message(); as text) {
      <div role="alert" class="border-b border-red-200 bg-red-50 text-sm text-red-800">
        <div class="mx-auto flex max-w-5xl items-center justify-between gap-4 px-4 py-2">
          <span>{{ text }}</span>
          <button type="button" class="font-medium underline" (click)="connection.clear()">
            Dismiss
          </button>
        </div>
      </div>
    }
  `,
})
export class ErrorBanner {
  protected readonly connection = inject(Connection);

  protected readonly message = computed(() => {
    switch (this.connection.problem()) {
      case 'offline':
        return OFFLINE_MESSAGE;
      case 'server':
        return SERVER_MESSAGE;
      default:
        return null;
    }
  });
}
