import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { Page, Task } from '../../core/api/api-types';
import { announcement } from './announcement';

function fake(value: Partial<Page<Task>> | undefined, loading = false, error: unknown = null) {
  const page =
    value && ({ page: 0, totalPages: 1, totalElements: 0, content: [], ...value } as Page<Task>);
  return {
    error: () => error,
    isLoading: signal(loading),
    hasValue: () => !!page,
    value: () => page,
  };
}

describe('announcement', () => {
  const say = (r: ReturnType<typeof fake>, noun = 'tasks') =>
    TestBed.runInInjectionContext(() => announcement(r, noun)());

  it('says it is loading before the first page', () => {
    expect(say(fake(undefined, true))).toBe('Loading your tasks…');
  });

  it('says the count and the page', () => {
    expect(say(fake({ totalElements: 12, page: 1, totalPages: 3 }))).toBe('12 tasks, page 2 of 3');
  });

  it('uses the singular for one task and counts an empty list as one page', () => {
    expect(say(fake({ totalElements: 1 }))).toBe('1 task, page 1 of 1');
    expect(say(fake({ totalElements: 0, totalPages: 0 }))).toBe('0 tasks, page 1 of 1');
  });

  it('says nothing on an error, which has its own alert', () => {
    expect(say(fake(undefined, false, new Error('x')))).toBe('');
  });
});
