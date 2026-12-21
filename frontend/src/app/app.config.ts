import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { catchError, firstValueFrom, of } from 'rxjs';
import { routes } from './app.routes';
import { ApiClient } from './core/api/api-client';
import { refreshInterceptor } from './core/api/refresh-interceptor';
import { Session } from './core/session/session';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withFetch(), withInterceptors([refreshInterceptor])),
    provideAppInitializer(async () => {
      const api = inject(ApiClient);
      const session = inject(Session);
      await firstValueFrom(api.get<void>('/api/auth/csrf').pipe(catchError(() => of(undefined))));
      session.load().subscribe();
    }),
  ],
};
