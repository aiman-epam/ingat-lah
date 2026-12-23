const DAY = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeZone: 'UTC' });

/**
 * A due date (`yyyy-MM-dd`) in the browser's locale. It has no time zone, so it is read as UTC and
 * shown as UTC: the same calendar day everywhere.
 */
export function formatDay(day: string): string {
  return DAY.format(new Date(`${day}T00:00:00Z`));
}
