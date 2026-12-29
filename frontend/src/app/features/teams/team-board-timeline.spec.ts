import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import {
  TaskStatus,
  TaskTimeline,
  Team,
  TimelineDurations,
  TimelineEntry,
} from '../../core/api/api-types';
import { Session } from '../../core/session/session';
import { aPage, aTask, aUser, failure, success } from '../../core/testing/api-fixtures';
import { shimDialog } from '../../core/testing/dialog-shim';
import { formatDuration } from './task-timeline';

const TEAM: Team = {
  id: 'team-1',
  name: 'Project Kancil',
  description: null,
  role: 'MEMBER',
  createdAt: '2026-12-20T02:00:00Z',
};
const SITI = { id: 'u-siti', fullName: 'Siti Aminah' };
const BUDI = { id: 'u-budi', fullName: 'Budi Hartono' };
const STATUS_ORDER: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'];
const NO_DURATIONS: TimelineDurations = {
  timeToStartSeconds: null,
  timeToFinishSeconds: null,
  leadTimeSeconds: null,
  finishedOnTime: null,
  heldByUserId: null,
};

function entry(overrides: Partial<TimelineEntry>): TimelineEntry {
  return {
    action: 'STATUS_CHANGED',
    field: 'status',
    oldValue: 'TODO',
    newValue: 'IN_PROGRESS',
    changedBy: SITI,
    createdAt: '2026-12-21T02:00:00Z',
    ...overrides,
  };
}

async function settle(harness: RouterTestingHarness) {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
    harness.detectChanges();
  }
}

async function setup() {
  shimDialog();
  await import('./team-board');
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes, withComponentInputBinding()),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  TestBed.inject(Session).signIn(aUser);
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl('/teams/team-1/board');
  const el = harness.routeNativeElement as HTMLElement;
  document.body.append(harness.fixture.nativeElement);

  http.expectOne('/api/teams/team-1').flush(success(TEAM));
  const tasks = [aTask({ id: 'task-1', teamId: 'team-1', title: 'Plan' })];
  for (const status of STATUS_ORDER) {
    http
      .expectOne((req) => req.url === '/api/tasks' && req.params.get('status') === status)
      .flush(success(aPage(status === 'TODO' ? tasks : [])));
  }
  await settle(harness);

  const byId = (testId: string) => el.querySelector<HTMLElement>(`[data-testid="${testId}"]`)!;
  const all = (testId: string) =>
    Array.from(el.querySelectorAll<HTMLElement>(`[data-testid="${testId}"]`));
  const text = (testId: string) => byId(testId).textContent!.replace(/\s+/g, ' ').trim();
  const click = async (testId: string) => {
    byId(testId).click();
    await settle(harness);
  };
  /** Answers what opening the dialog asks for: the timeline, and the members for the names. */
  const answer = async (timeline: TaskTimeline | 'missing', members = [SITI, BUDI]) => {
    const history = http.expectOne('/api/tasks/task-1/history');
    if (timeline === 'missing') {
      history.flush(failure('Task not found'), { status: 404, statusText: 'Not Found' });
    } else {
      history.flush(success(timeline));
    }
    http.expectOne('/api/teams/team-1/members?size=100').flush(
      success({
        content: members.map((user) => ({
          user,
          role: 'MEMBER',
          joinedAt: '2026-12-20T02:00:00Z',
        })),
        page: 0,
        size: 100,
        totalElements: members.length,
        totalPages: 1,
      }),
    );
    await settle(harness);
  };
  return { harness, http, el, byId, all, text, click, answer };
}

describe('the team task timeline', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  it('is not loaded with the board', async () => {
    const { http, byId } = await setup();

    // `verify()` in afterEach fails on any request still open: none may be for the history.
    expect(http.match((req) => req.url.endsWith('/history'))).toHaveLength(0);
    expect(byId('history').getAttribute('aria-label')).toBe('History: Plan');
  });

  it('loads once when opened, and shows each change with who made it, oldest first', async () => {
    const { byId, all, text, click, answer, http } = await setup();

    await click('history');
    expect(byId('loading')).not.toBeNull();
    await answer({
      entries: [
        entry({ action: 'CREATED', field: null, oldValue: null, newValue: null }),
        entry({ action: 'ASSIGNED', field: 'assignee', oldValue: null, newValue: 'u-budi' }),
        entry({ changedBy: BUDI }),
      ],
      durations: NO_DURATIONS,
    });

    const lines = all('entry').map((e) => e.textContent!.replace(/\s+/g, ' ').trim());
    expect(lines).toHaveLength(3);
    expect(lines[0]).toContain('Siti Aminah created the task');
    expect(lines[1]).toContain('Siti Aminah assigned it to Budi Hartono');
    expect(lines[2]).toContain('Budi Hartono moved it from To do to In progress');
    expect(text('time-to-start')).toBe('Unknown');
    expect(http.match(() => true)).toHaveLength(0);
  });

  it('shows the measures, and Unknown for the ones the API could not work out', async () => {
    const { text, click, answer } = await setup();

    await click('history');
    await answer({
      entries: [entry({ action: 'COMPLETED', oldValue: 'IN_REVIEW', newValue: 'DONE' })],
      durations: {
        timeToStartSeconds: 5400,
        timeToFinishSeconds: 104_400,
        leadTimeSeconds: null,
        finishedOnTime: false,
        heldByUserId: 'u-budi',
      },
    });

    expect(text('time-to-start')).toBe('1 h 30 min');
    expect(text('time-to-finish')).toBe('1 d 5 h');
    expect(text('lead-time')).toBe('Unknown');
    expect(text('on-time')).toBe('No');
    expect(text('held-by')).toBe('Budi Hartono');
  });

  it('says Unknown for every measure of a task that was never finished, never 0', async () => {
    const { byId, text, click, answer } = await setup();

    await click('history');
    await answer({ entries: [], durations: NO_DURATIONS });

    for (const id of ['time-to-start', 'time-to-finish', 'lead-time', 'on-time', 'held-by']) {
      expect(text(id)).toBe('Unknown');
    }
    expect(byId('no-entries')).not.toBeNull();
  });

  it('names a person who left the team as a former member', async () => {
    const { all, click, answer } = await setup();

    await click('history');
    await answer(
      {
        entries: [
          entry({ action: 'ASSIGNED', field: 'assignee', oldValue: 'u-gone', newValue: null }),
        ],
        durations: NO_DURATIONS,
      },
      [SITI],
    );

    expect(all('entry')[0].textContent).toContain('left it unassigned (was a former member)');
  });

  it('still shows the timeline when the members cannot be loaded', async () => {
    const { http, harness, all, click } = await setup();

    await click('history');
    http.expectOne('/api/tasks/task-1/history').flush(
      success({
        entries: [
          entry({ action: 'ASSIGNED', field: 'assignee', oldValue: null, newValue: 'u-budi' }),
        ],
        durations: NO_DURATIONS,
      }),
    );
    http
      .expectOne('/api/teams/team-1/members?size=100')
      .flush(failure('Not found'), { status: 404, statusText: 'Not Found' });
    await settle(harness);

    expect(all('entry')[0].textContent).toContain('assigned it to a former member');
  });

  it('says so when the task has no history to show', async () => {
    const { byId, click, answer } = await setup();

    await click('history');
    await answer('missing');

    expect(byId('missing').textContent).toContain("history isn't available");
    expect(byId('entries')).toBeNull();
  });

  it('works by keyboard: it opens in a dialog, Escape closes it, and focus returns to the icon', async () => {
    const { el, byId, click, answer, harness } = await setup();
    const opener = byId('history');
    opener.focus();

    await click('history');
    await answer({ entries: [], durations: NO_DURATIONS });
    const dialog = el.querySelector('dialog')!;
    expect(dialog.getAttribute('aria-labelledby')).toBe('timeline-title');
    expect(el.querySelector('#timeline-title')!.textContent).toContain('History: Plan');

    dialog.dispatchEvent(new Event('cancel', { cancelable: true }));
    await settle(harness);

    expect(el.querySelector('dialog')).toBeNull();
    expect(document.activeElement).toBe(opener);
  });

  it('closes with the Close button', async () => {
    const { el, click, answer } = await setup();

    await click('history');
    await answer({ entries: [], durations: NO_DURATIONS });
    await click('close');

    expect(el.querySelector('dialog')).toBeNull();
  });
});

describe('formatDuration', () => {
  it('uses the two biggest units', () => {
    expect(formatDuration(90_061)).toBe('1 d 1 h');
    expect(formatDuration(3_600)).toBe('1 h');
    expect(formatDuration(59)).toBe('under a minute');
  });
});
