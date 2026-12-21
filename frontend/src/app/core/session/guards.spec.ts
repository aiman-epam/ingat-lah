import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { aUser, failure, success } from '../testing/api-fixtures';
import { authGuard, guestGuard, safeReturnUrl } from './guards';
import { Session } from './session';

@Component({ template: '' })
class Page {}

describe('guards', () => {
  let session: Session;
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([
          { path: 'tasks', canActivate: [authGuard], component: Page },
          { path: 'login', canActivate: [guestGuard], component: Page },
        ]),
      ],
    });
    session = TestBed.inject(Session);
    router = TestBed.inject(Router);
  });

  it('sends an anonymous person to /login with the page they wanted', async () => {
    session.clear();

    await RouterTestingHarness.create('/tasks?status=DONE');

    expect(router.url).toBe('/login?returnUrl=%2Ftasks%3Fstatus%3DDONE');
  });

  it('lets a logged-in person in', async () => {
    session.signIn(aUser);

    await RouterTestingHarness.create('/tasks');

    expect(router.url).toBe('/tasks');
  });

  it('sends a logged-in person away from /login', async () => {
    session.signIn(aUser);

    await RouterTestingHarness.create('/login');

    expect(router.url).toBe('/tasks');
  });

  it('lets an anonymous person see /login', async () => {
    session.clear();

    await RouterTestingHarness.create('/login');

    expect(router.url).toBe('/login');
  });

  it('waits for the first check at start-up before it decides', async () => {
    const http = TestBed.inject(HttpTestingController);
    session.load().subscribe();
    let done = false;
    const navigation = RouterTestingHarness.create('/tasks').then(() => (done = true));
    await new Promise((resolve) => setTimeout(resolve, 10));
    expect(done).toBe(false);

    http.expectOne('/api/users/me').flush(success(aUser));
    await navigation;

    expect(router.url).toBe('/tasks');
  });

  it('treats a failed first check as not logged in for a private page', async () => {
    const http = TestBed.inject(HttpTestingController);
    session.load().subscribe();
    const navigation = RouterTestingHarness.create('/tasks');

    http.expectOne('/api/users/me').flush(failure('x'), { status: 500, statusText: 'Error' });
    await navigation;

    expect(router.url).toContain('/login');
  });
});

describe('safeReturnUrl', () => {
  it.each(['/tasks', '/tasks?status=DONE', '/teams/join'])('keeps the app path %s', (url) => {
    expect(safeReturnUrl(url)).toBe(url);
  });

  it.each([
    null,
    undefined,
    '',
    'https://evil.example',
    '//evil.example',
    '/\\evil.example',
    'tasks',
  ])('falls back to /tasks for %s', (url) => {
    expect(safeReturnUrl(url)).toBe('/tasks');
  });
});
