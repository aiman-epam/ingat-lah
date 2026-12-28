import { Service, inject } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, map, of, tap } from 'rxjs';
import { ApiClient } from '../api/api-client';
import { LoginResult, User } from '../api/api-types';
import { Session } from './session';

export interface Credentials {
  email: string;
  password: string;
}

export interface Registration extends Credentials {
  fullName: string;
}

/** Register, log in and log out. The tokens are cookies, so all this keeps is the user in `Session`. */
@Service()
export class Auth {
  private readonly api = inject(ApiClient);
  private readonly session = inject(Session);
  private readonly router = inject(Router);

  login(credentials: Credentials): Observable<User> {
    return this.api.post<LoginResult>('/api/auth/login', credentials).pipe(
      map((result) => result.user),
      tap((user) => this.session.signIn(user)),
    );
  }

  /**
   * Makes the account, or does nothing if the email is taken: the answer is the same, so it cannot be used to find out
   * who has an account. Nobody is logged in: the link in the email comes first.
   */
  register(registration: Registration): Observable<void> {
    return this.api.post<void>('/api/auth/register', registration);
  }

  /** The answer is the same for any email. */
  resendVerification(email: string): Observable<void> {
    return this.api.post<void>('/api/auth/verify/resend', { email });
  }

  /**
   * Uses the token from the link in the email, with the password of the account. A link that is wrong, expired or used,
   * or a password that is not the account's, is a 404.
   */
  verifyEmail(token: string, password: string): Observable<void> {
    return this.api.post<void>('/api/auth/verify', { token, password });
  }

  /** Clears the session whatever the server says: the person asked to leave. */
  logout(): Observable<void> {
    return this.api.post<void>('/api/auth/logout').pipe(
      catchError(() => of(undefined)),
      finalize(() => {
        this.session.clear();
        void this.router.navigate(['/login']);
      }),
    );
  }
}
