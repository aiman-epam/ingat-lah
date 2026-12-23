import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';
import { Session } from './core/session/session';
import { aUser } from './core/testing/api-fixtures';

function setup() {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes, withComponentInputBinding()),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  return { router: TestBed.inject(Router), session: TestBed.inject(Session) };
}

// The real routes, not a copy: the redirect order is what is under test.
describe('the root route', () => {
  it('sends a logged-out visitor on / to the login page', async () => {
    const { router, session } = setup();
    session.clear();

    await router.navigateByUrl('/');

    expect(router.url).toBe('/login?returnUrl=%2Ftasks');
  });

  it('sends a logged-in person on / to their tasks', async () => {
    const { router, session } = setup();
    session.signIn(aUser);

    await router.navigateByUrl('/');

    expect(router.url).toBe('/tasks');
    TestBed.inject(HttpTestingController).match(() => true);
  });
});

describe('the history route', () => {
  it('sends a logged-out visitor to the login page and back afterwards', async () => {
    const { router, session } = setup();
    session.clear();

    await router.navigateByUrl('/history?page=1');

    expect(router.url).toBe('/login?returnUrl=%2Fhistory%3Fpage%3D1');
  });
});

describe('the join route', () => {
  it('keeps the invite code after the # on the way to the login page', async () => {
    const { router, session } = setup();
    session.clear();

    await router.navigateByUrl('/join#a-code_123');

    expect(router.url).toBe('/login?returnUrl=%2Fjoin#a-code_123');
  });
});
