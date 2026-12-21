import { Service, inject } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, finalize, map, shareReplay, tap } from 'rxjs';
import { ApiClient } from '../api/api-client';
import { ApiError, LoginResult } from '../api/api-types';
import { Session } from './session';

/**
 * One refresh at a time: calls that fail while it runs wait for its result instead of starting their own.
 * Only a 401 from the refresh ends the login. A lost connection or a 5xx says nothing about the refresh token.
 */
@Service()
export class TokenRefresh {
  private readonly api = inject(ApiClient);
  private readonly session = inject(Session);
  private readonly router = inject(Router);
  private inFlight: Observable<void> | null = null;

  refresh(): Observable<void> {
    this.inFlight ??= this.api.post<LoginResult>('/api/auth/refresh').pipe(
      tap((result) => this.session.signIn(result.user)),
      map(() => undefined),
      tap({
        error: (error: ApiError) => {
          if (error.status === 401) {
            this.endLogin();
          }
        },
      }),
      finalize(() => {
        this.inFlight = null;
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    return this.inFlight;
  }

  private endLogin(): void {
    const startingUp = this.session.checking();
    this.session.clear();
    if (!startingUp) {
      void this.router.navigate(['/login']);
    }
  }
}
