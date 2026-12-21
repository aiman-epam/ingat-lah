import { Service, inject } from '@angular/core';
import { Observable, finalize, map, shareReplay, tap } from 'rxjs';
import { ApiClient } from '../api/api-client';
import { LoginResult } from '../api/api-types';
import { Session } from './session';

/** One refresh at a time: calls that fail while it runs wait for its result instead of starting their own. */
@Service()
export class TokenRefresh {
  private readonly api = inject(ApiClient);
  private readonly session = inject(Session);
  private inFlight: Observable<void> | null = null;

  refresh(): Observable<void> {
    this.inFlight ??= this.api.post<LoginResult>('/api/auth/refresh').pipe(
      tap((result) => this.session.signIn(result.user)),
      map(() => undefined),
      finalize(() => {
        this.inFlight = null;
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    return this.inFlight;
  }
}
