import { HttpClient, HttpErrorResponse, HttpParams, HttpResponse } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable, catchError, map, tap, throwError } from 'rxjs';
import { ApiEnvelope, ApiError } from './api-types';
import { Connection, OFFLINE_MESSAGE, SERVER_MESSAGE } from './connection';

export type QueryParams = Record<string, string | number | boolean | undefined>;

const REJECTED_MESSAGE = "That didn't work. Try again.";
const UNEXPECTED_MESSAGE = 'The server sent something unexpected. Try again.';

/**
 * The only place that sees the response envelope. Callers get `data`, or an `ApiError` for every failure:
 * an error envelope, a lost connection, or a body that is not JSON.
 */
@Service()
export class ApiClient {
  private readonly http = inject(HttpClient);
  private readonly connection = inject(Connection);

  get<T>(url: string, params?: QueryParams): Observable<T> {
    return this.send<T>('GET', url, undefined, params);
  }

  post<T>(url: string, body?: unknown): Observable<T> {
    return this.send<T>('POST', url, body);
  }

  put<T>(url: string, body?: unknown): Observable<T> {
    return this.send<T>('PUT', url, body);
  }

  patch<T>(url: string, body?: unknown): Observable<T> {
    return this.send<T>('PATCH', url, body);
  }

  delete<T>(url: string): Observable<T> {
    return this.send<T>('DELETE', url);
  }

  private send<T>(
    method: string,
    url: string,
    body?: unknown,
    params?: QueryParams,
  ): Observable<T> {
    return this.http
      .request<unknown>(method, url, { body, params: toHttpParams(params), observe: 'response' })
      .pipe(
        map((response) => unwrap<T>(response)),
        catchError((error: unknown) => throwError(() => toApiError(error))),
        tap({
          next: () => this.connection.clear(),
          error: (error: ApiError) => this.connection.failed(error.status),
        }),
      );
  }
}

function toHttpParams(params: QueryParams | undefined): HttpParams {
  let result = new HttpParams();
  for (const [key, value] of Object.entries(params ?? {})) {
    if (value !== undefined) {
      result = result.set(key, String(value));
    }
  }
  return result;
}

function unwrap<T>(response: HttpResponse<unknown>): T {
  const body = response.body;
  if (!isEnvelope(body)) {
    throw new ApiError(response.status, UNEXPECTED_MESSAGE);
  }
  if (!body.result) {
    throw new ApiError(response.status, body.msg, fieldErrorsOf(body.data));
  }
  return body.data as T;
}

function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error;
  }
  if (error instanceof HttpErrorResponse) {
    if (isEnvelope(error.error)) {
      return new ApiError(error.status, error.error.msg, fieldErrorsOf(error.error.data));
    }
    return new ApiError(error.status, messageFor(error.status));
  }
  return new ApiError(0, OFFLINE_MESSAGE);
}

function messageFor(status: number): string {
  if (status === 0) {
    return OFFLINE_MESSAGE;
  }
  if (status >= 500) {
    return SERVER_MESSAGE;
  }
  return status >= 400 ? REJECTED_MESSAGE : UNEXPECTED_MESSAGE;
}

function isEnvelope(body: unknown): body is ApiEnvelope<unknown> {
  if (typeof body !== 'object' || body === null) {
    return false;
  }
  const candidate = body as Record<string, unknown>;
  return typeof candidate['result'] === 'boolean' && typeof candidate['msg'] === 'string';
}

function fieldErrorsOf(data: unknown): Record<string, string> {
  if (typeof data !== 'object' || data === null || Array.isArray(data)) {
    return {};
  }
  const entries = Object.entries(data);
  return entries.every(([, value]) => typeof value === 'string')
    ? (Object.fromEntries(entries) as Record<string, string>)
    : {};
}
