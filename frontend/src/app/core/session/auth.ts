import { Service, inject } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, map, of, switchMap, tap, throwError } from 'rxjs';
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

/** The account was made, but the login after it failed. Signing up again would be a 409. */
export class LoginAfterRegisterError extends Error {
  constructor(override readonly cause: unknown) {
    super('The account exists, but logging in failed.');
    this.name = 'LoginAfterRegisterError';
  }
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

  /** The backend does not log in on register, so this logs in with the same credentials right after. */
  register(registration: Registration): Observable<User> {
    return this.api
      .post<User>('/api/auth/register', registration)
      .pipe(
        switchMap(() =>
          this.login({ email: registration.email, password: registration.password }).pipe(
            catchError((error: unknown) => throwError(() => new LoginAfterRegisterError(error))),
          ),
        ),
      );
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
