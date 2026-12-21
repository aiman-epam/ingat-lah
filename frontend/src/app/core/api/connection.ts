import { Service, signal } from '@angular/core';

export type ConnectionProblem = 'offline' | 'server';

export const OFFLINE_MESSAGE = "Can't reach the server. Check your connection and try again.";
export const SERVER_MESSAGE = 'Something went wrong on our side. Try again in a moment.';

/** What the shell banner shows: the last call could not reach the server, or the server failed. */
@Service()
export class Connection {
  private readonly problemSignal = signal<ConnectionProblem | null>(null);

  readonly problem = this.problemSignal.asReadonly();

  failed(status: number): void {
    if (status === 0) {
      this.problemSignal.set('offline');
    } else if (status >= 500) {
      this.problemSignal.set('server');
    }
  }

  clear(): void {
    this.problemSignal.set(null);
  }
}
