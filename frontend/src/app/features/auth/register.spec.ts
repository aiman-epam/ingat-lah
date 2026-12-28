import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../../core/session/session';
import { failure, success } from '../../core/testing/api-fixtures';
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

    http.expectOne('/api/auth/register').flush(success(), { status: 202, statusText: 'Accepted' });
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

  it('registers, logs nobody in, and says to check the email', async () => {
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
    register.flush(success(), { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();

    http.expectNone('/api/auth/login');
    expect(TestBed.inject(Session).status()).not.toBe('authenticated');
    expect(navigate).not.toHaveBeenCalled();
    expect(el.querySelector('h1')?.textContent).toContain('Check your email');
    expect(el.querySelector('[data-testid="check-email"]')?.textContent).toContain(
      'aiman@example.com',
    );
    expect(el.querySelector('form')).toBeNull();
  });

  it('can ask for the link again from the "check your email" page', async () => {
    const { fixture, el, http, fill } = setup();
    await fixture.whenStable();
    fill();
    submitForm(el);
    http.expectOne('/api/auth/register').flush(success(), { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();

    (el.querySelector('[data-testid="resend"]') as HTMLElement).click();
    const resend = http.expectOne('/api/auth/verify/resend');
    expect(resend.request.body).toEqual({ email: 'aiman@example.com' });
    resend.flush(success());
    await fixture.whenStable();

    expect(el.querySelector('[data-testid="resend-status"]')?.textContent).toContain(
      'a new one is on its way',
    );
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
});
