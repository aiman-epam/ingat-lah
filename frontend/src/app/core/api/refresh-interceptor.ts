import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { Session } from '../session/session';
import { TokenRefresh } from '../session/token-refresh';

const AUTH_PATH = '/api/auth/';

/**
 * A 401 on a call outside `/api/auth/` means the access token ran out: refresh once, then retry the call once.
 * A second 401 on the retry is passed on, so it cannot loop. If the refresh fails the login is over.
 */
export const refreshInterceptor: HttpInterceptorFn = (request, next) => {
  const tokenRefresh = inject(TokenRefresh);
  const session = inject(Session);
  const router = inject(Router);

  return next(request).pipe(
    catchError((error: unknown) => {
      if (
        !(error instanceof HttpErrorResponse) ||
        error.status !== 401 ||
        request.url.startsWith(AUTH_PATH)
      ) {
        return throwError(() => error);
      }
      return tokenRefresh.refresh().pipe(
        catchError(() => {
          const startingUp = session.status() === 'unknown';
          session.clear();
          if (!startingUp) {
            void router.navigate(['/login']);
          }
          return throwError(() => error);
        }),
        switchMap(() => next(request)),
      );
    }),
  );
};
