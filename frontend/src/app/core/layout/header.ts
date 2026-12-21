import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Auth } from '../session/auth';
import { Session } from '../session/session';

@Component({
  selector: 'app-header',
  imports: [RouterLink],
  template: `
    <header class="border-b border-slate-200 bg-white">
      <div class="mx-auto flex max-w-5xl items-center justify-between px-4 py-3">
        <a routerLink="/" class="text-lg font-semibold text-slate-900">Ingat-lah</a>
        <div class="flex items-center gap-3 text-sm text-slate-600">
          @if (session.user(); as user) {
            <span>{{ user.fullName }}</span>
            <button type="button" class="underline" (click)="logout()">Log out</button>
          }
        </div>
      </div>
    </header>
  `,
})
export class Header {
  protected readonly session = inject(Session);
  private readonly auth = inject(Auth);

  protected logout(): void {
    this.auth.logout().subscribe();
  }
}
