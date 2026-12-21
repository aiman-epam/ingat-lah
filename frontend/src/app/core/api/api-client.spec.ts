import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { failure, success } from '../testing/api-fixtures';
import { ApiClient } from './api-client';
import { ApiError } from './api-types';
import { Connection, OFFLINE_MESSAGE, SERVER_MESSAGE } from './connection';

describe('ApiClient', () => {
  let api: ApiClient;
  let http: HttpTestingController;
  let connection: Connection;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(ApiClient);
    http = TestBed.inject(HttpTestingController);
    connection = TestBed.inject(Connection);
  });

  afterEach(() => {
    http.verify();
  });

  it('gives back the data of a success envelope', async () => {
    const result = firstValueFrom(api.get<{ name: string }>('/api/things/1'));

    http.expectOne('/api/things/1').flush(success({ name: 'first' }));

    expect(await result).toEqual({ name: 'first' });
  });

  it('gives back null when a success envelope has no data', async () => {
    const result = firstValueFrom(api.delete<void>('/api/things/1'));

    http.expectOne('/api/things/1').flush(success());

    expect(await result).toBeNull();
  });

  it('turns an error envelope into an ApiError with its field errors', async () => {
    const result = firstValueFrom(api.post('/api/tasks', {}));

    http
      .expectOne('/api/tasks')
      .flush(failure('Validation failed', { title: 'must not be blank' }), {
        status: 400,
        statusText: 'Bad Request',
      });

    const error = await result.catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({
      status: 400,
      message: 'Validation failed',
      fieldErrors: { title: 'must not be blank' },
    });
  });

  it('has no field errors when the error envelope carries no data', async () => {
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http
      .expectOne('/api/tasks/1')
      .flush(failure('Task not found'), { status: 404, statusText: 'Not Found' });

    await expect(result).rejects.toMatchObject({
      status: 404,
      message: 'Task not found',
      fieldErrors: {},
    });
  });

  it('keeps the field errors that are text and drops the other values', async () => {
    const result = firstValueFrom(api.post('/api/tasks', {}));

    http
      .expectOne('/api/tasks')
      .flush(failure('Validation failed', { title: 'must not be blank', tags: ['x'] }), {
        status: 400,
        statusText: 'Bad Request',
      });

    await expect(result).rejects.toMatchObject({ fieldErrors: { title: 'must not be blank' } });
  });

  it('ignores error data that is not a map of field messages', async () => {
    const result = firstValueFrom(api.get('/api/health'));

    http.expectOne('/api/health').flush(failure('Service unavailable', ['a', 'b']), {
      status: 503,
      statusText: 'Service Unavailable',
    });

    await expect(result).rejects.toMatchObject({ status: 503, fieldErrors: {} });
  });

  it('turns a lost connection into an ApiError with status 0 and shows the banner', async () => {
    const result = firstValueFrom(api.get('/api/tasks'));

    http.expectOne('/api/tasks').error(new ProgressEvent('error'));

    await expect(result).rejects.toMatchObject({ status: 0, message: OFFLINE_MESSAGE });
    expect(connection.problem()).toBe('offline');
  });

  it('turns a body that is not JSON into an ApiError and shows the banner', async () => {
    const result = firstValueFrom(api.get('/api/tasks'));

    http
      .expectOne('/api/tasks')
      .flush('<html>Bad Gateway</html>', { status: 502, statusText: 'Bad Gateway' });

    await expect(result).rejects.toMatchObject({ status: 502, message: SERVER_MESSAGE });
    expect(connection.problem()).toBe('server');
  });

  it('turns a success response that is not an envelope into an ApiError', async () => {
    const result = firstValueFrom(api.get('/api/tasks'));

    http.expectOne('/api/tasks').flush({ hello: 'world' });

    await expect(result).rejects.toMatchObject({ status: 200 });
  });

  it('clears the banner after a call that works', async () => {
    const lost = firstValueFrom(api.get('/api/tasks'));
    http.expectOne('/api/tasks').error(new ProgressEvent('error'));
    await lost.catch(() => undefined);
    expect(connection.problem()).toBe('offline');

    const result = firstValueFrom(api.get('/api/tasks'));
    http.expectOne('/api/tasks').flush(success([]));
    await result;

    expect(connection.problem()).toBeNull();
  });

  it('does not show the banner for a 4xx', async () => {
    const result = firstValueFrom(api.get('/api/tasks/1'));

    http
      .expectOne('/api/tasks/1')
      .flush(failure('Task not found'), { status: 404, statusText: 'Not Found' });
    await result.catch(() => undefined);

    expect(connection.problem()).toBeNull();
  });

  it('leaves out query parameters that are undefined', () => {
    api.get('/api/tasks', { status: 'TODO', priority: undefined, page: 0 }).subscribe();

    const request = http.expectOne((r) => r.url === '/api/tasks');

    expect(request.request.params.keys().sort()).toEqual(['page', 'status']);
    expect(request.request.params.get('page')).toBe('0');
  });
});
