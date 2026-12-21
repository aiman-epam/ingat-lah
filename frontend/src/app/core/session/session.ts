import { Service, inject, signal } from '@angular/core';
import { Observable, catchError, defer, finalize, map, of, tap } from 'rxjs';
import { ApiClient } from '../api/api-client';
import { ApiError, User } from '../api/api-types';

export type SessionStatus = 'unknown' | 'anonymous' | 'authenticated';

@Service()
export class Session {
  private readonly api = inject(ApiClient);
  private readonly userSignal = signal<User | null>(null);
  private readonly statusSignal = signal<SessionStatus>('unknown');
  private readonly checkingSignal = signal(false);

  readonly user = this.userSignal.asReadonly();
  readonly status = this.statusSignal.asReadonly();
  /** True while the first check at start-up runs. */
  readonly checking = this.checkingSignal.asReadonly();

  /** Asks who is logged in. A lost connection or a 5xx leaves the status `unknown`. */
  load(): Observable<void> {
    return defer(() => {
      this.checkingSignal.set(true);
      return this.api.get<User>('/api/users/me');
    }).pipe(
      tap((user) => this.signIn(user)),
      map(() => undefined),
      catchError((error: ApiError) => {
        if (error.status === 401 && this.statusSignal() === 'unknown') {
          this.clear();
        }
        return of(undefined);
      }),
      finalize(() => this.checkingSignal.set(false)),
    );
  }

  signIn(user: User): void {
    this.userSignal.set(user);
    this.statusSignal.set('authenticated');
  }

  clear(): void {
    this.userSignal.set(null);
    this.statusSignal.set('anonymous');
  }
}
