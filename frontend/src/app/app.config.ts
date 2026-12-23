import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { TitleStrategy, provideRouter, withComponentInputBinding } from '@angular/router';
import { catchError, firstValueFrom, of, timeout } from 'rxjs';
import { routes } from './app.routes';
import { ApiClient } from './core/api/api-client';
import { refreshInterceptor } from './core/api/refresh-interceptor';
import { PageTitle } from './core/layout/page-title';
import { Session } from './core/session/session';

const CSRF_TIMEOUT_MS = 5000;

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    { provide: TitleStrategy, useExisting: PageTitle },
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withFetch(), withInterceptors([refreshInterceptor])),
    provideAppInitializer(async () => {
      const api = inject(ApiClient);
      const session = inject(Session);
      await firstValueFrom(
        api.get<void>('/api/auth/csrf').pipe(
          timeout(CSRF_TIMEOUT_MS),
          catchError(() => of(undefined)),
        ),
      );
      session.load().subscribe();
    }),
  ],
};
