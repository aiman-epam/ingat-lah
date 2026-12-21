import { ApiEnvelope, LoginResult, User } from '../api/api-types';

export const aUser: User = {
  id: '0198a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b',
  email: 'aiman@example.com',
  fullName: 'Aiman Razak',
  createdAt: '2026-12-10T02:15:00Z',
};

export const aLoginResult: LoginResult = { user: aUser, expiresIn: 900 };

export function success<T>(data: T | null = null): ApiEnvelope<T> {
  return { result: true, msg: 'Success', timestamp: '2026-12-21 10:00:00', data };
}

export function failure(msg: string, data: unknown = null): ApiEnvelope<unknown> {
  return { result: false, msg, timestamp: '2026-12-21 10:00:00', data };
}
