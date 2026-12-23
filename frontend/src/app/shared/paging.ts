export const PAGE_SIZE = 20;

/** What a list counts, for "1 team" and "2 teams". */
export interface Noun {
  one: string;
  many: string;
}

export const TASKS: Noun = { one: 'task', many: 'tasks' };

export function counted(count: number, noun: Noun): string {
  return `${count} ${count === 1 ? noun.one : noun.many}`;
}

/** The page in a URL, from 0. Anything else is the first page, so a hand-edited link never makes a 400. */
export function parsePage(page: string | undefined): number {
  return /^\d+$/.test(page ?? '') ? Number(page) : 0;
}
