import { HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationInitStatus } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { appConfig } from './app.config';
import { Session } from './core/session/session';
import { aUser, success } from './core/testing/api-fixtures';

describe('app start-up', () => {
  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
  });

  it('asks for the CSRF cookie first, and only then for the logged-in user', async () => {
    TestBed.configureTestingModule({
      providers: [...appConfig.providers, provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const init = TestBed.inject(ApplicationInitStatus);

    http.expectNone('/api/users/me');
    http.expectOne('/api/auth/csrf').flush(success());
    await init.donePromise;
    http.expectOne('/api/users/me').flush(success(aUser));

    expect(TestBed.inject(Session).status()).toBe('authenticated');
    http.verify();
  });

  it('still starts when the CSRF call fails', async () => {
    TestBed.configureTestingModule({
      providers: [...appConfig.providers, provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const init = TestBed.inject(ApplicationInitStatus);

    http.expectOne('/api/auth/csrf').error(new ProgressEvent('error'));
    await init.donePromise;

    http.expectOne('/api/users/me').error(new ProgressEvent('error'));
    expect(TestBed.inject(Session).status()).toBe('unknown');
    http.verify();
  });

  it('sends the CSRF header on a write and not on a read', async () => {
    TestBed.configureTestingModule({
      providers: [...appConfig.providers, provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/auth/csrf').flush(success());
    await TestBed.inject(ApplicationInitStatus).donePromise;
    http.expectOne('/api/users/me').flush(success(aUser));
    document.cookie = 'XSRF-TOKEN=token-123';

    TestBed.inject(HttpClient).post('/api/tasks', {}).subscribe();
    TestBed.inject(HttpClient).get('/api/tasks').subscribe();

    const write = http.expectOne({ method: 'POST', url: '/api/tasks' });
    const read = http.expectOne({ method: 'GET', url: '/api/tasks' });
    expect(write.request.headers.get('X-XSRF-TOKEN')).toBe('token-123');
    expect(read.request.headers.has('X-XSRF-TOKEN')).toBe(false);
    http.verify();
  });

  it('starts anyway when the CSRF call never answers', async () => {
    vi.useFakeTimers();
    try {
      TestBed.configureTestingModule({
        providers: [...appConfig.providers, provideHttpClientTesting()],
      });
      const http = TestBed.inject(HttpTestingController);
      const init = TestBed.inject(ApplicationInitStatus);
      http.expectOne('/api/auth/csrf');

      await vi.advanceTimersByTimeAsync(5000);
      await init.donePromise;

      http.expectOne('/api/users/me');
      http.verify({ ignoreCancelled: true });
    } finally {
      vi.useRealTimers();
    }
  });
});
