import { Signal, effect, signal } from '@angular/core';

/**
 * Returns a function that marks the resource out of date. `reload()` does nothing while a load is
 * running, and that load may predate the change, so the reload waits for it. Call in a constructor
 * or a field initializer.
 */
export function reloadAfterChange(resource: {
  isLoading: Signal<boolean>;
  reload(): boolean;
}): () => void {
  const stale = signal(false);
  effect(() => {
    if (stale() && !resource.isLoading()) {
      stale.set(false);
      resource.reload();
    }
  });
  return () => stale.set(true);
}
