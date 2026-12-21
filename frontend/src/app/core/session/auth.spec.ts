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

  it('register logs in with the same credentials right after', async () => {
    const registration = { email: 'a@b.co', password: 'secret-pass', fullName: 'Aiman' };
    const result = firstValueFrom(auth.register(registration));

    http
      .expectOne('/api/auth/register')
      .flush(success(aUser), { status: 201, statusText: 'Created' });
    const login = http.expectOne('/api/auth/login');
    expect(login.request.body).toEqual({ email: 'a@b.co', password: 'secret-pass' });
    login.flush(success(aLoginResult));

    await result;
    expect(session.user()).toEqual(aUser);
  });

  it('register does not log in when register fails', async () => {
    const result = firstValueFrom(
      auth.register({ email: 'a@b.co', password: 'secret-pass', fullName: 'Aiman' }),
    );

    http
      .expectOne('/api/auth/register')
      .flush(failure('Email is already registered'), { status: 409, statusText: 'Conflict' });

    await expect(result).rejects.toMatchObject({ status: 409 });
    expect(session.status()).toBe('unknown');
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
