import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../../core/session/session';
import { aLoginResult, aUser, failure, success } from '../../core/testing/api-fixtures';
import { alerts, submitForm, type } from '../../core/testing/form-helpers';
import { Login } from './login';
import { Register } from './register';

function setup() {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  const fixture = TestBed.createComponent(Register);
  const el = fixture.nativeElement as HTMLElement;
  const http = TestBed.inject(HttpTestingController);
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  const fill = (values: { fullName?: string; email?: string; password?: string } = {}) => {
    type(el, '#fullName', values.fullName ?? 'Aiman Razak');
    type(el, '#email', values.email ?? 'aiman@example.com');
    type(el, '#password', values.password ?? 'a-long-password-1');
  };
  return { fixture, el, http, navigate, fill };
}

const field = (el: HTMLElement, id: string) => el.querySelector(id)?.parentElement as HTMLElement;

describe('Register', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('asks for every field', async () => {
    const { fixture, el } = setup();
    await fixture.whenStable();

    submitForm(el);
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['Enter your name.', 'Enter your email.', 'Choose a password.']);
  });

  it('rejects a password under 8 bytes', async () => {
    const { fixture, el, fill } = setup();
    await fixture.whenStable();
    fill({ password: 'short' });

    submitForm(el);
    await fixture.whenStable();

    expect(alerts(field(el, '#password'))).toEqual(['Use at least 8 bytes.']);
  });

  it('counts bytes, not characters: 25 three-byte letters are 75 bytes', async () => {
    const { fixture, el, fill } = setup();
    await fixture.whenStable();
    fill({ password: 'あ'.repeat(25) });

    submitForm(el);
    await fixture.whenStable();

    expect(alerts(field(el, '#password'))).toEqual(['Use at most 72 bytes.']);
  });

  it('accepts 24 three-byte letters, exactly 72 bytes', async () => {
    const { fixture, el, http, fill } = setup();
    await fixture.whenStable();
    fill({ password: 'あ'.repeat(24) });

    submitForm(el);

    http
      .expectOne('/api/auth/register')
      .flush(success(aUser), { status: 201, statusText: 'Created' });
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await fixture.whenStable();
  });

  it('rejects a name over 100 characters and a blank name', async () => {
    const { fixture, el, fill } = setup();
    await fixture.whenStable();
    fill({ fullName: 'a'.repeat(101) });
    submitForm(el);
    await fixture.whenStable();
    expect(alerts(field(el, '#fullName'))).toEqual(['Keep your name to 100 characters.']);

    type(el, '#fullName', '   ');
    await fixture.whenStable();
    expect(alerts(field(el, '#fullName'))).toEqual(['Enter your name.']);
  });

  it('registers, logs in with the same credentials and goes to /tasks', async () => {
    const { fixture, el, http, navigate, fill } = setup();
    await fixture.whenStable();
    fill();

    submitForm(el);
    const register = http.expectOne('/api/auth/register');
    expect(register.request.body).toEqual({
      fullName: 'Aiman Razak',
      email: 'aiman@example.com',
      password: 'a-long-password-1',
    });
    register.flush(success(aUser), { status: 201, statusText: 'Created' });
    await fixture.whenStable();
    const login = http.expectOne('/api/auth/login');
    expect(login.request.body).toEqual({
      email: 'aiman@example.com',
      password: 'a-long-password-1',
    });
    login.flush(success(aLoginResult));
    await fixture.whenStable();

    expect(TestBed.inject(Session).status()).toBe('authenticated');
    expect(navigate).toHaveBeenCalledWith('/tasks');
  });

  it('goes back to the returnUrl, with what follows #, after signing up', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'register', component: Register }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const harness = await RouterTestingHarness.create('/register?returnUrl=%2Fjoin#a-code_123');
    const el = harness.routeNativeElement as HTMLElement;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    type(el, '#fullName', 'Aiman Razak');
    type(el, '#email', 'aiman@example.com');
    type(el, '#password', 'a-long-password-1');

    submitForm(el);
    http
      .expectOne('/api/auth/register')
      .flush(success(aUser), { status: 201, statusText: 'Created' });
    await harness.fixture.whenStable();
    http.expectOne('/api/auth/login').flush(success(aLoginResult));
    await harness.fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith('/join#a-code_123');
  });

  it('keeps the way back when switching between sign up and log in', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Login },
          { path: 'register', component: Register },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    const harness = await RouterTestingHarness.create('/login?returnUrl=%2Fjoin#a-code_123');
    const link = () => harness.routeNativeElement!.querySelector('a')!.getAttribute('href');
    expect(link()).toBe('/register?returnUrl=%2Fjoin#a-code_123');

    await harness.navigateByUrl('/register?returnUrl=%2Fjoin#a-code_123');
    expect(link()).toBe('/login?returnUrl=%2Fjoin#a-code_123');
  });

  it('shows a taken email on the email field', async () => {
    const { fixture, el, http, navigate, fill } = setup();
    await fixture.whenStable();
    fill();

    submitForm(el);
    http
      .expectOne('/api/auth/register')
      .flush(failure('Email is already registered'), { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    expect(alerts(field(el, '#email'))).toEqual(['Email is already registered']);
    expect(alerts(el)).toHaveLength(1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows "Too many attempts, try again later" on a 429', async () => {
    const { fixture, el, http, navigate, fill } = setup();
    await fixture.whenStable();
    fill();

    submitForm(el);
    http.expectOne('/api/auth/register').flush(failure('Too many attempts, try again later'), {
      status: 429,
      statusText: 'Too Many Requests',
    });
    await fixture.whenStable();

    expect(alerts(el)).toEqual(['Too many attempts, try again later']);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows the API field errors next to their inputs', async () => {
    const { fixture, el, http, fill } = setup();
    await fixture.whenStable();
    fill();

    submitForm(el);
    http
      .expectOne('/api/auth/register')
      .flush(
        failure('Validation failed', { fullName: 'must not be blank', email: 'must be valid' }),
        {
          status: 400,
          statusText: 'Bad Request',
        },
      );
    await fixture.whenStable();

    expect(alerts(field(el, '#fullName'))).toEqual(['must not be blank']);
    expect(alerts(field(el, '#email'))).toEqual(['must be valid']);
    expect(alerts(field(el, '#password'))).toEqual([]);
  });

  it('tells the person to log in when the account exists but the login failed', async () => {
    const { fixture, el, http, navigate, fill } = setup();
    await fixture.whenStable();
    fill();

    submitForm(el);
    http
      .expectOne('/api/auth/register')
      .flush(success(aUser), { status: 201, statusText: 'Created' });
    await fixture.whenStable();
    http
      .expectOne('/api/auth/login')
      .flush(failure('Invalid email or password'), { status: 401, statusText: 'Unauthorized' });
    await new Promise((resolve) => setTimeout(resolve));
    await fixture.whenStable();

    expect(alerts(el)).toEqual([
      'Your account is ready, but logging in failed. Log in with the same details.',
    ]);
    expect(navigate).not.toHaveBeenCalled();
  });
});
