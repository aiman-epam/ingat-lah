import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Task } from '../../core/api/api-types';
import { aPage, aTask, failure, success } from '../../core/testing/api-fixtures';
import { shimDialog } from '../../core/testing/dialog-shim';
import { TaskHistory } from './task-history';

const ID = aTask().id;
const DEFAULTS = { sort: 'completedAt,desc', page: '0', size: '20', scope: 'all' };

function aDoneTask(overrides: Partial<Task> = {}): Task {
  return aTask({ status: 'DONE', completedAt: '2026-12-22T06:30:00Z', ...overrides });
}

/** Lets a navigation and the resource finish, then renders. `whenStable()` would hang on an open request. */
async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

async function setup(url = '/history') {
  shimDialog();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'history', component: TaskHistory }], withComponentInputBinding()),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, TaskHistory);
  const el = harness.routeNativeElement as HTMLElement;
  // Focus only works on elements that are in the document.
  document.body.append(harness.fixture.nativeElement);

  /** The request the page made. Matches on the params, whatever their order. */
  const request = (params: Record<string, string> = DEFAULTS) =>
    http.expectOne(
      (req) =>
        req.url === '/api/tasks/history' &&
        req.params.keys().length === Object.keys(params).length &&
        Object.entries(params).every(([k, v]) => req.params.get(k) === v),
    );
  const byId = (testId: string) => el.querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const click = async (testId: string) => {
    byId(testId)!.click();
    await settle(harness);
  };
  const rows = () => Array.from(el.querySelectorAll('[data-testid="task"]'));

  return { harness, http, el, router: TestBed.inject(Router), request, byId, click, rows };
}

describe('TaskHistory', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  it('asks for the last finished first and shows the rows in that order', async () => {
    const { harness, request, rows } = await setup();
    request().flush(
      success(
        aPage([
          aDoneTask({ id: 'b', title: 'Second', priority: 'HIGH' }),
          aDoneTask({ id: 'a', title: 'First', completedAt: '2026-12-20T01:00:00Z' }),
        ]),
      ),
    );
    await settle(harness);

    const format = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
    expect(rows()).toHaveLength(2);
    expect(rows()[0].textContent).toContain('Second');
    expect(rows()[0].textContent).toContain('High');
    expect(rows()[0].querySelector('[data-testid="finished"]')!.textContent).toContain(
      format.format(new Date('2026-12-22T06:30:00Z')),
    );
    expect(rows()[0].querySelectorAll('button.btn-icon')).toHaveLength(2);
    expect(rows()[1].textContent).toContain('First');
  });

  it('takes the sort and page from the URL', async () => {
    const { harness, el, request, byId } = await setup('/history?sort=title,asc&page=1');
    request({ ...DEFAULTS, sort: 'title,asc', page: '1' }).flush(
      success(aPage([aDoneTask()], { page: 1, totalPages: 2 })),
    );
    await settle(harness);

    expect(el.querySelector<HTMLSelectElement>('#sort')!.value).toBe('title,asc');
    expect(byId('page-info')!.textContent).toContain('Page 2 of 2');
  });

  it('ignores a sort by status and a bad page', async () => {
    const { harness, el, request } = await setup('/history?sort=status,asc&page=-1');
    request().flush(success(aPage([])));
    await settle(harness);

    expect(el.querySelector<HTMLSelectElement>('#sort')!.value).toBe('completedAt,desc');
  });

  it('writes the sort and page to the URL, which drives the request', async () => {
    const { harness, el, router, request, click } = await setup();
    const page = success(aPage([aDoneTask()], { totalElements: 21, totalPages: 2 }));
    request().flush(page);
    await settle(harness);

    await click('next');
    expect(router.url).toBe('/history?page=1');
    request({ ...DEFAULTS, page: '1' }).flush(page);
    await settle(harness);

    const sort = el.querySelector<HTMLSelectElement>('#sort')!;
    sort.value = 'priority,desc';
    sort.dispatchEvent(new Event('change'));
    await settle(harness);
    expect(router.url).toBe('/history?sort=priority,desc');
    request({ ...DEFAULTS, sort: 'priority,desc' }).flush(page);
    await settle(harness);
  });

  describe('scope', () => {
    it('asks for the scope in the URL and marks its chip', async () => {
      const { harness, request, byId } = await setup('/history?scope=team');
      request({ ...DEFAULTS, scope: 'team' }).flush(success(aPage([aDoneTask()])));
      await settle(harness);

      expect(byId('scope-team')!.getAttribute('aria-pressed')).toBe('true');
      expect(byId('scope-all')!.getAttribute('aria-pressed')).toBe('false');
    });

    it('falls back to All for an unknown scope', async () => {
      const { harness, request, byId } = await setup('/history?scope=nope');
      request().flush(success(aPage([])));
      await settle(harness);

      expect(byId('scope-all')!.getAttribute('aria-pressed')).toBe('true');
    });

    it('writes the chip to the URL and goes back to the first page', async () => {
      const { harness, router, request, click } = await setup('/history?page=2');
      request({ ...DEFAULTS, page: '2' }).flush(
        success(aPage([aDoneTask()], { page: 2, totalPages: 3 })),
      );
      await settle(harness);

      await click('scope-personal');
      expect(router.url).toBe('/history?scope=personal');
      request({ ...DEFAULTS, scope: 'personal' }).flush(success(aPage([aDoneTask()])));
      await settle(harness);

      await click('scope-all');
      expect(router.url).toBe('/history');
      request().flush(success(aPage([aDoneTask()])));
      await settle(harness);
    });

    it('shows the team name on a team row only', async () => {
      const { harness, http, request, rows } = await setup();
      request().flush(
        success(
          aPage([
            aDoneTask({ id: 'p', title: 'Mine' }),
            aDoneTask({ id: 't', title: 'Ours', teamId: 'team-1' }),
          ]),
        ),
      );
      await settle(harness);
      http
        .expectOne((r) => r.url === '/api/teams')
        .flush(
          success({
            content: [{ id: 'team-1', name: 'Platform', role: 'MEMBER', createdAt: '' }],
          }),
        );
      await settle(harness);

      expect(rows()[0].querySelector('[data-testid="team"]')).toBeNull();
      expect(rows()[1].querySelector('[data-testid="team"]')!.textContent).toContain('Platform');
      expect(
        rows()[1].querySelector('[data-testid="team-link"]')!.getAttribute('href'),
        'the team name goes to its dashboard',
      ).toBe('/teams/team-1');
      expect(rows()[0].querySelector('[data-testid="reopen"]')).not.toBeNull();
      expect(rows()[0].querySelector('[data-testid="delete"]')).not.toBeNull();
      expect(
        rows()[1].querySelector('[data-testid="actions"]'),
        'a team row has no menu',
      ).toBeNull();
      expect(rows()[1].querySelector('[data-testid="reopen"]')).toBeNull();
      expect(rows()[1].querySelector('[data-testid="delete"]')).toBeNull();
    });

    it('still lists the rows with a plain "Team" when the teams cannot load', async () => {
      const { harness, http, request, rows } = await setup();
      request().flush(success(aPage([aDoneTask({ teamId: 'team-1' })])));
      await settle(harness);
      http
        .expectOne((r) => r.url === '/api/teams')
        .flush(failure('Boom'), { status: 500, statusText: 'Server Error' });
      await settle(harness);

      expect(rows()).toHaveLength(1);
      expect(rows()[0].querySelector('[data-testid="team"]')!.textContent).toContain('Team');
      expect(rows()[0].querySelector('[data-testid="team-link"]')).toBeNull();
    });

    it('shows the name of a team the user left as plain text, with no link', async () => {
      const { harness, http, request, rows } = await setup();
      request().flush(success(aPage([aDoneTask({ teamId: 'gone-team' })])));
      await settle(harness);
      http.expectOne((r) => r.url === '/api/teams').flush(success({ content: [] }));
      await settle(harness);

      expect(rows()[0].querySelector('[data-testid="team"]')!.textContent).toContain('Team');
      expect(rows()[0].querySelector('[data-testid="team-link"]')).toBeNull();
    });

    it('does not ask for the teams again on a new page', async () => {
      const { harness, http, request, click } = await setup();
      const page = success(
        aPage([aDoneTask({ teamId: 'team-1' })], { totalElements: 21, totalPages: 2 }),
      );
      request().flush(page);
      await settle(harness);
      http.expectOne((r) => r.url === '/api/teams').flush(success({ content: [] }));
      await settle(harness);

      await click('next');
      request({ ...DEFAULTS, page: '1' }).flush(page);
      await settle(harness);
      // afterEach verify() fails on a second /api/teams request.
    });

    it('does not ask for teams when no row belongs to one', async () => {
      const { harness, request } = await setup();
      request().flush(success(aPage([aDoneTask()])));
      await settle(harness);
      // afterEach verify() fails on an unexpected /api/teams request.
    });

    it.each([
      ['personal', 'No personal task finished yet.'],
      ['team', 'No team task of yours finished yet.'],
    ])('has its own empty text for %s', async (scope, text) => {
      const { harness, request, byId } = await setup(`/history?scope=${scope}`);
      request({ ...DEFAULTS, scope }).flush(success(aPage([])));
      await settle(harness);

      expect(byId('empty')!.textContent).toContain(text);
    });
  });

  it('says so when nothing is finished', async () => {
    const { harness, request, byId } = await setup();
    request().flush(success(aPage([])));
    await settle(harness);

    expect(byId('empty')!.textContent).toContain(
      'Nothing finished yet. No pressure. Some pressure.',
    );
  });

  it('offers the first page when this one is past the end', async () => {
    const { harness, router, request, byId, click } = await setup('/history?page=3');
    request({ ...DEFAULTS, page: '3' }).flush(
      success(aPage([], { page: 3, totalElements: 2, totalPages: 1 })),
    );
    await settle(harness);
    expect(byId('empty')!.textContent).not.toContain('Nothing finished yet');

    await click('first-page');
    expect(router.url).toBe('/history');
    request().flush(success(aPage([aDoneTask()])));
    await settle(harness);
  });

  it('shows why it did not load, and tries again', async () => {
    const { harness, request, byId, click, rows } = await setup();
    request().flush(failure('No history today'), { status: 400, statusText: 'Error' });
    await settle(harness);
    expect(byId('retry')!.parentElement!.textContent).toContain('No history today');

    await click('retry');
    request().flush(success(aPage([aDoneTask()])));
    await settle(harness);
    expect(rows()).toHaveLength(1);
  });

  it('reopens a task once, removes its row and moves focus to the heading', async () => {
    const { harness, http, el, request, byId, click, rows } = await setup();
    request().flush(success(aPage([aDoneTask()])));
    await settle(harness);

    await click('reopen');
    await click('reopen');
    const patch = http.expectOne(`/api/tasks/${ID}/status`);
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ status: 'TODO' });
    patch.flush(success(aTask()));
    await settle(harness);
    request().flush(success(aPage([])));
    await settle(harness);

    expect(rows()).toHaveLength(0);
    expect(byId('notice')!.textContent).toContain('Reopened.');
    expect(document.activeElement).toBe(el.querySelector('h1'));
  });

  it('keeps the row and says why when reopening fails', async () => {
    const { harness, http, request, byId, click, rows } = await setup();
    request().flush(success(aPage([aDoneTask()])));
    await settle(harness);

    await click('reopen');
    http
      .expectOne(`/api/tasks/${ID}/status`)
      .flush(failure('Not now'), { status: 409, statusText: 'Error' });
    await settle(harness);

    expect(byId('action-error')!.textContent).toContain('Not now');
    expect(rows()).toHaveLength(1);
  });

  it('reloads when the task to reopen is gone', async () => {
    const { harness, http, request, byId, click, rows } = await setup();
    request().flush(success(aPage([aDoneTask()])));
    await settle(harness);

    await click('reopen');
    http
      .expectOne(`/api/tasks/${ID}/status`)
      .flush(failure('Task not found'), { status: 404, statusText: 'Error' });
    await settle(harness);
    request().flush(success(aPage([])));
    await settle(harness);

    expect(byId('action-error')!.textContent).toContain('Task not found');
    expect(rows()).toHaveLength(0);
  });

  it('asks first when deleting a personal task, then deletes it and reloads', async () => {
    const { harness, http, el, request, byId, click, rows } = await setup();
    request().flush(success(aPage([aDoneTask()])));
    await settle(harness);

    await click('delete');
    expect(el.querySelector('dialog')).not.toBeNull();
    http.expectNone(`/api/tasks/${ID}`);

    await click('confirm-delete');
    http.expectOne(`/api/tasks/${ID}`).flush(success(null));
    await settle(harness);
    request().flush(success(aPage([])));
    await settle(harness);

    expect(rows()).toHaveLength(0);
    expect(byId('notice')!.textContent).toContain('Deleted');
    expect(document.activeElement).toBe(el.querySelector('h1'));
  });
});
