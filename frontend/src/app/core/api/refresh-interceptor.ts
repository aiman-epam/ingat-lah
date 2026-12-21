import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';
import { TokenRefresh } from '../session/token-refresh';
import { ApiError } from './api-types';

const AUTH_PATH = '/api/auth/';

/**
 * A 401 on a call outside `/api/auth/` means the access token ran out: refresh once, then retry the call once.
 * A second 401 on the retry is passed on, so it cannot loop. If the refresh itself fails, the caller gets the
 * original 401 (the login is over, see `TokenRefresh`) or the refresh's own error (a lost connection, a 5xx).
 */
export const refreshInterceptor: HttpInterceptorFn = (request, next) => {
  const tokenRefresh = inject(TokenRefresh);

  return next(request).pipe(
    catchError((error: unknown) => {
      if (
        !(error instanceof HttpErrorResponse) ||
        error.status !== 401 ||
        new URL(request.url, location.origin).pathname.startsWith(AUTH_PATH)
      ) {
        return throwError(() => error);
      }
      return tokenRefresh.refresh().pipe(
        catchError((refreshError: ApiError) =>
          throwError(() => (refreshError.status === 401 ? error : refreshError)),
        ),
        switchMap(() => next(request)),
      );
    }),
  );
};
