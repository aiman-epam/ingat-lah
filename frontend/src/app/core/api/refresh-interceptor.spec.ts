import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { Session } from '../session/session';
import { aLoginResult, aUser, failure, success } from '../testing/api-fixtures';
import { ApiClient } from './api-client';
import { refreshInterceptor } from './refresh-interceptor';

const UNAUTHORIZED = { status: 401, statusText: 'Unauthorized' };

describe('refreshInterceptor', () => {
  let api: ApiClient;
  let http: HttpTestingController;
  let session: Session;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([refreshInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    api = TestBed.inject(ApiClient);
    http = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => http.verify());

  it('retries a call once after one refresh, and signs in with the refreshed user', async () => {
    const result = firstValueFrom(api.get<string>('/api/tasks/1'));

    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);
    http.expectOne('/api/auth/refresh').flush(success(aLoginResult));
    http.expectOne('/api/tasks/1').flush(success('the task'));

    expect(await result).toBe('the task');
    expect(session.user()).toEqual(aUser);
    expect(session.status()).toBe('authenticated');
  });

  it('shares one refresh between three calls that fail together, then retries all three', async () => {
    const results = ['/api/a', '/api/b', '/api/c'].map((url) =>
      firstValueFrom(api.get<string>(url)),
    );

    for (const url of ['/api/a', '/api/b', '/api/c']) {
      http.expectOne(url).flush(failure('Authentication required'), UNAUTHORIZED);
    }
    http.expectOne('/api/auth/refresh').flush(success(aLoginResult));
    for (const url of ['/api/a', '/api/b', '/api/c']) {
      http.expectOne(url).flush(success(`data of ${url}`));
    }

    expect(await Promise.all(results)).toEqual([
      'data of /api/a',
      'data of /api/b',
      'data of /api/c',
    ]);
  });

  it('clears the session and goes to /login when the refresh fails', async () => {
    session.signIn(aUser);
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);
    http.expectOne('/api/auth/refresh').flush(failure('Authentication required'), UNAUTHORIZED);

    await expect(result).rejects.toMatchObject({ status: 401 });
    expect(session.status()).toBe('anonymous');
    expect(session.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('clears the session without a redirect when the first check at start-up is rejected', async () => {
    const check = firstValueFrom(session.load());

    http.expectOne('/api/users/me').flush(failure('Authentication required'), UNAUTHORIZED);
    http.expectOne('/api/auth/refresh').flush(failure('Authentication required'), UNAUTHORIZED);
    await check;

    expect(session.status()).toBe('anonymous');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('goes to /login when the refresh is rejected after a start-up check that lost the connection', async () => {
    const check = firstValueFrom(session.load());
    http.expectOne('/api/users/me').error(new ProgressEvent('error'));
    await check;
    expect(session.status()).toBe('unknown');

    const result = firstValueFrom(api.get('/api/tasks/1'));
    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);
    http.expectOne('/api/auth/refresh').flush(failure('Authentication required'), UNAUTHORIZED);

    await expect(result).rejects.toMatchObject({ status: 401 });
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('goes to /login once when three calls fail together and the refresh is rejected', async () => {
    session.signIn(aUser);
    const urls = ['/api/a', '/api/b', '/api/c'];
    const results = urls.map((url) => firstValueFrom(api.get(url)).catch((e: unknown) => e));

    for (const url of urls) {
      http.expectOne(url).flush(failure('Authentication required'), UNAUTHORIZED);
    }
    http.expectOne('/api/auth/refresh').flush(failure('Authentication required'), UNAUTHORIZED);
    await Promise.all(results);

    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('keeps the session when the refresh cannot reach the server', async () => {
    session.signIn(aUser);
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);
    http.expectOne('/api/auth/refresh').error(new ProgressEvent('error'));

    await expect(result).rejects.toMatchObject({ status: 0 });
    expect(session.status()).toBe('authenticated');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('keeps the session when the refresh gets a 5xx', async () => {
    session.signIn(aUser);
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);
    http
      .expectOne('/api/auth/refresh')
      .flush(failure('An unexpected error occurred'), { status: 503, statusText: 'Unavailable' });

    await expect(result).rejects.toMatchObject({ status: 503 });
    expect(session.status()).toBe('authenticated');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not refresh a 401 from an auth call written as an absolute URL', async () => {
    const url = `${location.origin}/api/auth/login`;
    const result = firstValueFrom(api.post(url, {}));

    http.expectOne(url).flush(failure('Invalid email or password'), UNAUTHORIZED);

    await expect(result).rejects.toMatchObject({ status: 401 });
    http.expectNone('/api/auth/refresh');
  });

  it('does not refresh when the retry gets a 401 too', async () => {
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);
    http.expectOne('/api/auth/refresh').flush(success(aLoginResult));
    http.expectOne('/api/tasks/1').flush(failure('Authentication required'), UNAUTHORIZED);

    await expect(result).rejects.toMatchObject({ status: 401 });
    http.expectNone('/api/auth/refresh');
  });

  it('does not refresh when a login gets a 401', async () => {
    const result = firstValueFrom(api.post('/api/auth/login', {}));

    http.expectOne('/api/auth/login').flush(failure('Invalid email or password'), UNAUTHORIZED);

    await expect(result).rejects.toMatchObject({
      status: 401,
      message: 'Invalid email or password',
    });
    http.expectNone('/api/auth/refresh');
  });

  it('does not refresh for an error that is not a 401', async () => {
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http
      .expectOne('/api/tasks/1')
      .flush(failure('Task not found'), { status: 404, statusText: 'Not Found' });

    await expect(result).rejects.toMatchObject({ status: 404 });
    http.expectNone('/api/auth/refresh');
  });

  it('starts a new refresh for a later 401, after the first one is done', async () => {
    for (const url of ['/api/first', '/api/second']) {
      const result = firstValueFrom(api.get<string>(url));
      http.expectOne(url).flush(failure('Authentication required'), UNAUTHORIZED);
      http.expectOne('/api/auth/refresh').flush(success(aLoginResult));
      http.expectOne(url).flush(success('ok'));
      expect(await result).toBe('ok');
    }
  });
});
