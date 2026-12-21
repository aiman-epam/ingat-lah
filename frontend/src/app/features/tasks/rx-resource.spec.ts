import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Injector, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { TestBed } from '@angular/core/testing';
import { ApiClient } from '../../core/api/api-client';
import { ApiError } from '../../core/api/api-types';
import { failure, success } from '../../core/testing/api-fixtures';

// The spike for FE 4.0: does rxResource over ApiClient fit the list?
describe('rxResource over ApiClient', () => {
  function setup() {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const api = TestBed.inject(ApiClient);
    const status = signal('TODO');
    const resource = rxResource({
      injector: TestBed.inject(Injector),
      params: () => ({ status: status() }),
      stream: ({ params }) => api.get<string>('/api/x', params),
    });
    return { status, resource, http: TestBed.inject(HttpTestingController) };
  }

  it('cancels the old request when the params change', async () => {
    const { status, resource, http } = setup();
    TestBed.tick();
    const first = http.expectOne('/api/x?status=TODO');

    status.set('DONE');
    TestBed.tick();

    expect(first.cancelled).toBe(true);
    http.expectOne('/api/x?status=DONE').flush(success('done'));
    await Promise.resolve();
    expect(resource.value()).toBe('done');
  });

  it('keeps the ApiError', async () => {
    const { resource, http } = setup();
    TestBed.tick();

    http
      .expectOne('/api/x?status=TODO')
      .flush(failure('Nope'), { status: 400, statusText: 'Bad Request' });
    TestBed.tick();
    await Promise.resolve();

    expect(resource.error()).toBeInstanceOf(ApiError);
    expect((resource.error() as ApiError).message).toBe('Nope');
  });
});
