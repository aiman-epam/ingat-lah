import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Session } from '../../core/session/session';
import { aLoginResult, failure, success } from '../../core/testing/api-fixtures';
import { alerts, submitForm, type } from '../../core/testing/form-helpers';
import { Login } from './login';

function setup(returnUrl?: string, fragment: string | null = null) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: {
            queryParamMap: convertToParamMap(returnUrl ? { returnUrl } : {}),
            fragment,
          },
        },
      },
    ],
  });
  const fixture = TestBed.createComponent(Login);
  const el = fixture.nativeElement as HTMLElement;
  const http = TestBed.inject(HttpTestingController);
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  return { fixture, el, http, navigate };
}

describe('Login', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('shows messages and sends nothing when the form is empty', async () => {
    const { fixture, el } = setup();
    await fixture.whenStable();

    submitForm(el);
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['Enter your email.', 'Enter your password.']);
  });

  it('rejects an email without an @', async () => {
    const { fixture, el } = setup();
    await fixture.whenStable();
    type(el, '#email', 'nope');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['That does not look like an email address.']);
  });

  it('logs in and goes to /tasks', async () => {
    const { fixture, el, http, navigate } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await fixture.whenStable();

    expect(TestBed.inject(Session).status()).toBe('authenticated');
    expect(navigate).toHaveBeenCalledWith('/tasks');
  });

  it('goes back to the returnUrl after login', async () => {
    const { fixture, el, http, navigate } = setup('/tasks?status=DONE');
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith('/tasks?status=DONE');
  });

  it('puts the part after # back on the returnUrl', async () => {
    const { fixture, el, http, navigate } = setup('/join', 'a-code_123');
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith('/join#a-code_123');
  });

  it.each([
    [undefined, '/tasks'],
    ['//evil.example', '/tasks'],
  ])('drops the part after # when the returnUrl is %s', async (returnUrl, expected) => {
    const { fixture, el, http, navigate } = setup(returnUrl, 'a-code_123');
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith(expected);
  });

  it('ignores a returnUrl that leaves the app', async () => {
    const { fixture, el, http, navigate } = setup('//evil.example');
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith('/tasks');
  });

  it('shows the API message for wrong credentials and stays put', async () => {
    const { fixture, el, http, navigate } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'wrong-pass');

    submitForm(el);
    http
      .expectOne('/api/auth/login')
      .flush(failure('Invalid email or password'), { status: 401, statusText: 'Unauthorized' });
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['Invalid email or password']);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('says to verify the email on a 403, and offers a new link', async () => {
    const { fixture, el, http, navigate } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'a-long-password-1');

    submitForm(el);
    http
      .expectOne('/api/auth/login')
      .flush(failure('Verify your email first. We sent you a link'), {
        status: 403,
        statusText: 'Forbidden',
      });
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['Verify your email first. We sent you a link']);
    expect(navigate).not.toHaveBeenCalled();
    (el.querySelector('[data-testid="resend"]') as HTMLElement).click();
    const resend = http.expectOne('/api/auth/verify/resend');
    expect(resend.request.body).toEqual({ email: 'aiman@example.com' });
    resend.flush(success());
  });

  it('offers no new link for a 403 that is not about the email (a bad CSRF token)', async () => {
    const { fixture, el, http } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'a-long-password-1');

    submitForm(el);
    http
      .expectOne('/api/auth/login')
      .flush(failure('Access denied'), { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();

    expect(el.querySelector('[data-testid="resend"]')).toBeNull();
  });

  it('offers no new link after a wrong password', async () => {
    const { fixture, el, http } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'wrong-pass');

    submitForm(el);
    http
      .expectOne('/api/auth/login')
      .flush(failure('Invalid email or password'), { status: 401, statusText: 'Unauthorized' });
    await fixture.whenStable();

    expect(el.querySelector('[data-testid="resend"]')).toBeNull();
  });

  it('shows "Too many attempts, try again later" on a 429, and stays put', async () => {
    const { fixture, el, http, navigate } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'wrong-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').flush(failure('Too many attempts, try again later'), {
      status: 429,
      statusText: 'Too Many Requests',
    });
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['Too many attempts, try again later']);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('puts a server field error next to its input', async () => {
    const { fixture, el, http } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http
      .expectOne('/api/auth/login')
      .flush(failure('Validation failed', { password: 'size must be at most 72' }), {
        status: 400,
        statusText: 'Bad Request',
      });
    await fixture.whenStable();

    const passwordField = el.querySelector('#password')?.parentElement;
    expect(alerts(passwordField as HTMLElement)).toEqual(['size must be at most 72']);
    expect(alerts(el)).toHaveLength(1);
  });

  it('leaves a lost connection to the banner', async () => {
    const { fixture, el, http } = setup();
    await fixture.whenStable();
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'secret-pass');

    submitForm(el);
    http.expectOne('/api/auth/login').error(new ProgressEvent('error'));
    await fixture.whenStable();

    expect(alerts(el)).toEqual([]);
  });
});
