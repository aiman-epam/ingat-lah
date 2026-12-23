import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { Auth } from '../session/auth';
import { Session } from '../session/session';

@Component({
  selector: 'app-header',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <header class="border-b border-slate-200 bg-white">
      <div class="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-3 px-4 py-3">
        <div class="flex items-center gap-4">
          <a routerLink="/" class="text-lg font-semibold text-slate-900">Ingat-lah</a>
          @if (session.user()) {
            <nav class="flex gap-3 text-sm text-slate-600" aria-label="Main">
              @for (link of links; track link.path) {
                <a
                  [routerLink]="link.path"
                  routerLinkActive="font-semibold text-slate-900"
                  ariaCurrentWhenActive="page"
                  >{{ link.label }}</a
                >
              }
            </nav>
          }
        </div>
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
  protected readonly links = [
    { path: '/tasks', label: 'Tasks' },
    { path: '/history', label: 'History' },
    { path: '/teams', label: 'Teams' },
  ];
  protected readonly session = inject(Session);
  private readonly auth = inject(Auth);

  protected logout(): void {
    this.auth.logout().subscribe();
  }
}
