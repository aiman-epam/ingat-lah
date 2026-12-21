import { ApiEnvelope, LoginResult, Page, Task, User } from '../api/api-types';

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

export function aTask(overrides: Partial<Task> = {}): Task {
  return {
    id: '0198a3b4-0000-7000-8000-000000000001',
    version: 0,
    title: 'Write the report',
    description: null,
    status: 'TODO',
    priority: 'MEDIUM',
    dueDate: null,
    teamId: null,
    owner: { id: aUser.id, fullName: aUser.fullName },
    assignee: null,
    completedAt: null,
    createdAt: '2026-12-20T02:00:00Z',
    updatedAt: '2026-12-20T02:00:00Z',
    ...overrides,
  };
}

export function aPage(content: Task[], overrides: Partial<Page<Task>> = {}): Page<Task> {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length ? 1 : 0,
    ...overrides,
  };
}
