import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { aLoginResult, aUser, failure, success } from '../testing/api-fixtures';
import { Auth } from './auth';
import { Session } from './session';

describe('Auth', () => {
  let auth: Auth;
  let session: Session;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    auth = TestBed.inject(Auth);
    session = TestBed.inject(Session);
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => http.verify());

  it('login signs in with the returned user', async () => {
    const result = firstValueFrom(auth.login({ email: 'a@b.co', password: 'secret-pass' }));

    const request = http.expectOne('/api/auth/login');
    expect(request.request.body).toEqual({ email: 'a@b.co', password: 'secret-pass' });
    request.flush(success(aLoginResult));

    expect(await result).toEqual(aUser);
    expect(session.status()).toBe('authenticated');
  });

  it('register sends the sign-up and logs nobody in', async () => {
    const registration = { email: 'a@b.co', password: 'secret-pass', fullName: 'Aiman' };
    const result = firstValueFrom(auth.register(registration));

    const request = http.expectOne('/api/auth/register');
    expect(request.request.body).toEqual(registration);
    request.flush(success(), { status: 202, statusText: 'Accepted' });

    await result;
    http.expectNone('/api/auth/login');
    expect(session.status()).toBe('unknown');
  });

  it('resendVerification and verifyEmail post what the API expects', async () => {
    const resent = firstValueFrom(auth.resendVerification('a@b.co'));
    const resend = http.expectOne('/api/auth/verify/resend');
    expect(resend.request.body).toEqual({ email: 'a@b.co' });
    resend.flush(success());
    await resent;

    const verified = firstValueFrom(auth.verifyEmail('the-token', 'secret-pass'));
    const verify = http.expectOne('/api/auth/verify');
    expect(verify.request.body).toEqual({ token: 'the-token', password: 'secret-pass' });
    verify.flush(success());
    await verified;
  });

  it('logout calls the server, clears the session and goes to /login', async () => {
    session.signIn(aUser);
    const done = firstValueFrom(auth.logout());

    http.expectOne('/api/auth/logout').flush(success());
    await done;

    expect(session.status()).toBe('anonymous');
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('logout still ends the session when the server cannot be reached', async () => {
    session.signIn(aUser);
    const done = firstValueFrom(auth.logout());

    http.expectOne('/api/auth/logout').error(new ProgressEvent('error'));
    await done;

    expect(session.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});
