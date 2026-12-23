import { Signal, computed } from '@angular/core';
import { Page } from '../core/api/api-types';
import { Noun, TASKS, counted } from './paging';

interface PagedResource {
  error(): unknown;
  isLoading: Signal<boolean>;
  hasValue(): boolean;
  value(): Page<unknown> | undefined;
}

/**
 * One short sentence for a screen reader, in place of a live region around the whole list (that
 * reads every row again on each change). An error says nothing here: it has its own alert.
 */
export function announcement(
  list: PagedResource,
  noun: string,
  unit: Noun = TASKS,
): Signal<string> {
  return computed(() => {
    if (list.error()) {
      return '';
    }
    const page = list.value();
    if (!page) {
      return list.isLoading() ? `Loading your ${noun}…` : '';
    }
    if (list.isLoading()) {
      return `Loading your ${noun}…`;
    }
    return `${counted(page.totalElements, unit)}, page ${page.page + 1} of ${Math.max(page.totalPages, 1)}`;
  });
}
