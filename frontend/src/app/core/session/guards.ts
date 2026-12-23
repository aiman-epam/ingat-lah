import { inject } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, filter, first, map } from 'rxjs';
import { Session } from './session';

const DEFAULT_PAGE = '/tasks';

/** Waits for the first check at start-up, so a refresh of the page does not bounce a logged-in person. */
function checked(session: Session): Observable<void> {
  return toObservable(session.checking).pipe(
    filter((checking) => !checking),
    first(),
    map(() => undefined),
  );
}

/** Only an app path is allowed: `//evil.com` and `https://...` would turn a login into a redirect off-site. */
export function safeReturnUrl(value: unknown): string {
  if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//')) {
    return DEFAULT_PAGE;
  }
  if (value.includes('\\')) {
    return DEFAULT_PAGE;
  }
  return value;
}

/** Where to go after a login: the app path in `returnUrl`, with what follows `#` put back. */
export function returnTarget(route: ActivatedRouteSnapshot): string {
  const wanted = route.queryParamMap.get('returnUrl');
  const path = safeReturnUrl(wanted);
  // A `#` on a login with no (or a rejected) `returnUrl` is not an invite code: it goes nowhere.
  return route.fragment && path === wanted ? `${path}#${route.fragment}` : path;
}

/**
 * What follows `#` stays there: a query string reaches the server when the page is reloaded, and an
 * invite code is a secret.
 */
function loginTree(router: Router, wanted: string): UrlTree {
  return router.createUrlTree(['/login'], {
    queryParams: { returnUrl: wanted.split('#')[0] },
    fragment: router.parseUrl(wanted).fragment ?? undefined,
  });
}

/** A page that needs a login. Anyone else goes to `/login?returnUrl=...`. */
export const authGuard: CanActivateFn = (_route, state): Observable<boolean | UrlTree> => {
  const session = inject(Session);
  const router = inject(Router);
  return checked(session).pipe(
    map(() => (session.status() === 'authenticated' ? true : loginTree(router, state.url))),
  );
};

/** Login and register pages. A logged-in person goes on to the app. */
export const guestGuard: CanActivateFn = (): Observable<boolean | UrlTree> => {
  const session = inject(Session);
  const router = inject(Router);
  return checked(session).pipe(
    map(() => (session.status() === 'authenticated' ? router.createUrlTree([DEFAULT_PAGE]) : true)),
  );
};
