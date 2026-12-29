import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Task, TaskStatus, Team } from '../../core/api/api-types';
import { aPage, aTask, failure, success } from '../../core/testing/api-fixtures';
import { TeamBoard } from './team-board';

const TEAM: Team = {
  id: 'team-1',
  name: 'Project Kancil',
  description: null,
  role: 'MEMBER',
  createdAt: '2026-12-20T02:00:00Z',
};
const STATUS_ORDER: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'];

function aTeamTask(overrides: Partial<Task> = {}): Task {
  return aTask({ teamId: 'team-1', ...overrides });
}

/** Lets a navigation and the resources finish, then renders. `whenStable()` would hang on an open request. */
async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

async function setup(url = '/teams/team-1/board') {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [{ path: 'teams/:teamId/board', component: TeamBoard }],
        withComponentInputBinding(),
      ),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, TeamBoard);
  const el = harness.routeNativeElement as HTMLElement;
  // Focus only works on elements that are in the document.
  document.body.append(harness.fixture.nativeElement);

  /** The request of one column. Matches on the params, whatever their order. */
  const columnRequest = (status: TaskStatus, params: Record<string, string> = {}) => {
    const expected = { sort: 'priority,desc', page: '0', size: '100', ...params };
    return http.expectOne(
      (req) =>
        req.url === '/api/tasks' &&
        req.params.get('teamId') === 'team-1' &&
        req.params.get('status') === status &&
        req.params.keys().length === Object.keys(expected).length + 2 &&
        Object.entries(expected).every(([k, v]) => req.params.get(k) === v),
    );
  };
  const answer = (
    status: TaskStatus,
    tasks: Task[],
    overrides: Parameters<typeof aPage>[1] = {},
    params: Record<string, string> = {},
  ) => columnRequest(status, params).flush(success(aPage(tasks, overrides)));
  /** The team and the four columns, each with the tasks given. */
  const load = async (tasks: Partial<Record<TaskStatus, Task[]>> = {}) => {
    http.expectOne('/api/teams/team-1').flush(success(TEAM));
    for (const status of STATUS_ORDER) {
      answer(status, tasks[status] ?? []);
    }
    await settle(harness);
  };

  const byId = (testId: string) => el.querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const column = (status: TaskStatus) =>
    el.querySelector<HTMLElement>(`[data-testid="column-${status}"]`)!;
  const cards = (status: TaskStatus) =>
    Array.from(column(status).querySelectorAll<HTMLElement>('[data-testid="card"]'));
  const titles = (status: TaskStatus) =>
    cards(status).map((c) => c.querySelector('[data-testid="title"]')!.textContent!.trim());
  const card = (id: string) => el.querySelector<HTMLElement>(`#move-${id}`)!.closest('li')!;
  /** Picks a column in the card's Move to choice and presses Move. */
  const move = async (id: string, to: TaskStatus) => {
    const choice = el.querySelector<HTMLSelectElement>(`#move-${id}`)!;
    choice.value = to;
    card(id).querySelector<HTMLElement>('[data-testid="move"]')!.click();
    await settle(harness);
  };
  const patch = (id: string) => http.expectOne(`/api/tasks/${id}/status`);

  /** jsdom has no DragEvent: a plain event with the one thing the board reads from it. */
  const drag = (type: string, target: Element, extra: Record<string, unknown> = {}) => {
    const event = new Event(type, { bubbles: true, cancelable: true });
    Object.defineProperty(event, 'dataTransfer', {
      value: { setData: vi.fn(), effectAllowed: '' },
    });
    Object.assign(event, extra);
    target.dispatchEvent(event);
    return event;
  };

  return {
    harness,
    http,
    el,
    router: TestBed.inject(Router),
    columnRequest,
    answer,
    load,
    byId,
    column,
    cards,
    titles,
    card,
    move,
    patch,
    drag,
  };
}

describe('TeamBoard', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    Reflect.deleteProperty(navigator, 'clipboard');
    document.body.innerHTML = '';
  });

  it('asks for the team and each column on its own, by priority', async () => {
    const { byId, titles, load } = await setup();
    expect(byId('loading-team')).not.toBeNull();

    await load({
      TODO: [aTeamTask({ id: 'a', title: 'Plan' }), aTeamTask({ id: 'b', title: 'Draft' })],
      IN_PROGRESS: [aTeamTask({ id: 'c', title: 'Build', status: 'IN_PROGRESS' })],
      IN_REVIEW: [aTeamTask({ id: 'd', title: 'Check', status: 'IN_REVIEW' })],
      DONE: [aTeamTask({ id: 'e', title: 'Ship', status: 'DONE' })],
    });

    expect(byId('team-name')!.textContent).toContain('Project Kancil');
    expect(titles('TODO')).toEqual(['Plan', 'Draft']);
    expect(titles('IN_PROGRESS')).toEqual(['Build']);
    expect(titles('IN_REVIEW')).toEqual(['Check']);
    expect(titles('DONE')).toEqual(['Ship']);
  });

  it('shows the priority, the due date and who it is assigned to', async () => {
    const { card, load } = await setup();
    await load({
      TODO: [
        aTeamTask({
          id: 'a',
          priority: 'HIGH',
          dueDate: '2099-12-31',
          assignee: { id: 'u1', fullName: 'Siti Aminah' },
        }),
        aTeamTask({ id: 'b', assignee: null }),
      ],
    });

    const text = card('a').textContent!;
    expect(text).toContain('High');
    expect(text).toContain('Due ');
    expect(text).toContain('Siti Aminah');
    expect(card('b').textContent).toContain('Unassigned');
    expect(card('b').querySelector('[data-testid="due"]')).toBeNull();
  });

  it('marks an overdue task that is not done', async () => {
    const { card, load } = await setup();
    await load({
      TODO: [aTeamTask({ id: 'a', dueDate: '2000-01-01' })],
      DONE: [aTeamTask({ id: 'b', status: 'DONE', dueDate: '2000-01-01' })],
    });

    expect(card('a').querySelector('[data-testid="due"]')!.textContent).toContain('Overdue');
    expect(card('b').querySelector('[data-testid="due"]')!.textContent).not.toContain('Overdue');
  });

  it('counts each column and says when one is empty', async () => {
    const { http, harness, column, answer } = await setup();
    http.expectOne('/api/teams/team-1').flush(success(TEAM));
    answer('TODO', [aTeamTask()], { totalElements: 7 });
    for (const status of ['IN_PROGRESS', 'IN_REVIEW', 'DONE'] as const) {
      answer(status, []);
    }
    await settle(harness);

    expect(column('TODO').querySelector('[data-testid="count"]')!.textContent).toContain('(7)');
    expect(column('DONE').querySelector('[data-testid="empty"]')).not.toBeNull();
  });

  describe('sorting', () => {
    it('takes the sort from the URL and sends it to every column', async () => {
      const { http, harness, el, columnRequest } = await setup(
        '/teams/team-1/board?sort=dueDate,asc',
      );
      http.expectOne('/api/teams/team-1').flush(success(TEAM));
      for (const status of STATUS_ORDER) {
        columnRequest(status, { sort: 'dueDate,asc' }).flush(success(aPage([])));
      }
      await settle(harness);

      expect(el.querySelector<HTMLSelectElement>('#sort')!.value).toBe('dueDate,asc');
    });

    it('ignores a sort the board does not offer', async () => {
      const { el, load } = await setup('/teams/team-1/board?sort=title,asc');
      await load();

      expect(el.querySelector<HTMLSelectElement>('#sort')!.value).toBe('priority,desc');
    });

    it('writes a new sort to the URL and loads every column again', async () => {
      const { harness, router, el, columnRequest, load } = await setup();
      await load();

      const sort = el.querySelector<HTMLSelectElement>('#sort')!;
      sort.value = 'dueDate,asc';
      sort.dispatchEvent(new Event('change'));
      await settle(harness);

      expect(router.url).toBe('/teams/team-1/board?sort=dueDate,asc');
      for (const status of STATUS_ORDER) {
        columnRequest(status, { sort: 'dueDate,asc' }).flush(success(aPage([])));
      }
      await settle(harness);
    });
  });

  describe('show more', () => {
    it('offers no Show more when a column is whole', async () => {
      const { byId, load } = await setup();
      await load({ TODO: [aTeamTask()] });

      expect(byId('more')).toBeNull();
    });

    it('asks for page 1 and shows both pages', async () => {
      const { http, harness, byId, titles, columnRequest, answer } = await setup();
      http.expectOne('/api/teams/team-1').flush(success(TEAM));
      answer('TODO', [aTeamTask({ id: 'a', title: 'First' })], {
        totalElements: 101,
        totalPages: 2,
      });
      for (const status of ['IN_PROGRESS', 'IN_REVIEW', 'DONE'] as const) {
        answer(status, []);
      }
      await settle(harness);

      byId('more')!.click();
      await settle(harness);
      // Every loaded page is asked for again, since a move shifts what is on each.
      columnRequest('TODO', { page: '0' }).flush(
        success(aPage([aTeamTask({ id: 'a', title: 'First' })], { totalElements: 101 })),
      );
      columnRequest('TODO', { page: '1' }).flush(
        success(aPage([aTeamTask({ id: 'b', title: 'Last' })], { page: 1, totalElements: 101 })),
      );
      await settle(harness);

      expect(titles('TODO')).toEqual(['First', 'Last']);
    });
  });

  describe('moving a card', () => {
    const todo = aTeamTask({ id: 'a', title: 'Plan' });

    it('offers the other three columns, the next one first', async () => {
      const { el, load } = await setup();
      await load({ TODO: [todo] });

      const values = Array.from(
        el.querySelectorAll<HTMLOptionElement>('#move-a option'),
        (o) => o.value,
      );
      expect(values).toEqual(['IN_PROGRESS', 'IN_REVIEW', 'DONE']);
    });

    it('sends only the status, then loads the two columns again and says so', async () => {
      const { harness, byId, move, patch, answer, load } = await setup();
      await load({ TODO: [todo] });

      await move('a', 'IN_REVIEW');
      const request = patch('a');
      expect(request.request.method).toBe('PATCH');
      expect(request.request.body).toEqual({ status: 'IN_REVIEW' });
      request.flush(success(aTeamTask({ id: 'a', status: 'IN_REVIEW' })));
      await settle(harness);
      answer('TODO', []);
      answer('IN_REVIEW', [aTeamTask({ id: 'a', title: 'Plan', status: 'IN_REVIEW' })]);
      await settle(harness);

      expect(byId('notice')!.textContent).toContain('Moved “Plan” to In review.');
    });

    it('moves focus to the column it went to', async () => {
      const { harness, el, move, patch, answer, load } = await setup();
      await load({ TODO: [todo] });

      await move('a', 'DONE');
      patch('a').flush(success(aTeamTask({ id: 'a', status: 'DONE' })));
      await settle(harness);
      answer('TODO', []);
      answer('DONE', [aTeamTask({ id: 'a', title: 'Plan', status: 'DONE' })]);
      await settle(harness);

      expect(document.activeElement).toBe(el.querySelector('#column-DONE'));
    });

    it('moves one card at a time', async () => {
      const { harness, card, move, patch, answer, load } = await setup();
      await load({ TODO: [todo] });

      await move('a', 'DONE');
      await move('a', 'IN_REVIEW');
      // Not `disabled`, which would drop keyboard focus.
      const button = card('a').querySelector<HTMLButtonElement>('[data-testid="move"]')!;
      expect(button.disabled).toBe(false);
      expect(button.getAttribute('aria-disabled')).toBe('true');
      // `expectOne` fails when there are two.
      patch('a').flush(success(aTeamTask({ id: 'a', status: 'DONE' })));
      await settle(harness);
      answer('TODO', []);
      answer('DONE', []);
      await settle(harness);
    });

    it('shows why a move was refused, and leaves the card where it was', async () => {
      const { harness, byId, titles, move, patch, load } = await setup();
      await load({ TODO: [todo] });

      await move('a', 'DONE');
      patch('a').flush(failure('Only members can do this'), {
        status: 403,
        statusText: 'Forbidden',
      });
      await settle(harness);

      expect(byId('action-error')!.textContent).toContain('Only members can do this');
      expect(byId('notice')!.textContent!.trim()).toBe('');
      expect(titles('TODO')).toEqual(['Plan']);
    });

    it('loads the column again when the task is gone', async () => {
      const { harness, byId, titles, move, patch, answer, load } = await setup();
      await load({ TODO: [todo] });

      await move('a', 'DONE');
      patch('a').flush(failure('Task not found'), { status: 404, statusText: 'Not Found' });
      await settle(harness);
      answer('TODO', []);
      await settle(harness);

      expect(byId('action-error')!.textContent).toContain('Task not found');
      expect(titles('TODO')).toEqual([]);
    });

    it('leaves a lost connection to the shell banner', async () => {
      const { harness, byId, move, patch, load } = await setup();
      await load({ TODO: [todo] });

      await move('a', 'DONE');
      patch('a').error(new ProgressEvent('error'));
      await settle(harness);

      expect(byId('action-error')).toBeNull();
    });
  });

  describe('dragging a card', () => {
    const todo = aTeamTask({ id: 'a', title: 'Plan' });

    it('moves a card dropped on another column', async () => {
      const { harness, byId, card, column, drag, patch, answer, load } = await setup();
      await load({ TODO: [todo] });

      drag('dragstart', card('a'));
      const over = drag('dragover', column('IN_PROGRESS'));
      expect(over.defaultPrevented).toBe(true);
      drag('drop', column('IN_PROGRESS'));
      await settle(harness);

      const request = patch('a');
      expect(request.request.body).toEqual({ status: 'IN_PROGRESS' });
      request.flush(success(aTeamTask({ id: 'a', status: 'IN_PROGRESS' })));
      await settle(harness);
      answer('TODO', []);
      answer('IN_PROGRESS', [aTeamTask({ id: 'a', title: 'Plan', status: 'IN_PROGRESS' })]);
      await settle(harness);
      expect(byId('notice')!.textContent).toContain('Moved “Plan” to In progress.');
    });

    it('does not take a card dropped on its own column', async () => {
      const { harness, card, column, drag, load } = await setup();
      await load({ TODO: [todo] });

      drag('dragstart', card('a'));
      const over = drag('dragover', column('TODO'));
      drag('drop', column('TODO'));
      await settle(harness);

      expect(over.defaultPrevented).toBe(false);
      // `verify()` in afterEach: no request was made.
    });

    it('ignores a drop that did not start on a card', async () => {
      const { harness, column, drag, load } = await setup();
      await load({ TODO: [todo] });

      const over = drag('dragover', column('DONE'));
      drag('drop', column('DONE'));
      await settle(harness);

      expect(over.defaultPrevented).toBe(false);
    });

    it('highlights the column it would drop on, and stops when the drag ends', async () => {
      const { harness, card, column, drag, load } = await setup();
      await load({ TODO: [todo] });

      drag('dragstart', card('a'));
      drag('dragover', column('DONE'));
      await settle(harness);
      expect(column('DONE').className).toContain('border-blue-500');

      drag('dragend', card('a'));
      await settle(harness);
      expect(column('DONE').className).not.toContain('border-blue-500');
    });
  });

  describe('when something is wrong', () => {
    it.each([404, 400])('says a team that is not yours is gone, for a %i', async (status) => {
      const { http, harness, byId, el } = await setup();
      http
        .expectOne('/api/teams/team-1')
        .flush(failure('Team not found'), { status, statusText: 'Error' });
      for (const s of STATUS_ORDER) {
        http
          .expectOne((r) => r.url === '/api/tasks' && r.params.get('status') === s)
          .flush(success(aPage([])));
      }
      await settle(harness);

      expect(byId('gone')!.textContent).toContain("This team is gone, or it isn't yours.");
      expect(el.querySelector('[data-testid^="column-"]')).toBeNull();
    });

    it('offers a retry when the team did not load', async () => {
      const { http, harness, byId, el } = await setup();
      http
        .expectOne('/api/teams/team-1')
        .flush(failure('An unexpected error occurred'), { status: 500, statusText: 'Error' });
      for (const s of STATUS_ORDER) {
        http
          .expectOne((r) => r.url === '/api/tasks' && r.params.get('status') === s)
          .flush(success(aPage([])));
      }
      await settle(harness);
      expect(byId('retry')).not.toBeNull();

      byId('retry')!.click();
      await settle(harness);
      http.expectOne('/api/teams/team-1').flush(success(TEAM));
      await settle(harness);
      expect(el.querySelector('[data-testid="team-name"]')!.textContent).toContain('Kancil');
    });

    it('shows a column that did not load on its own, with a retry, and keeps the others', async () => {
      const { http, harness, column, titles, answer, columnRequest } = await setup();
      http.expectOne('/api/teams/team-1').flush(success(TEAM));
      answer('TODO', [aTeamTask({ id: 'a', title: 'Plan' })]);
      columnRequest('IN_PROGRESS').flush(failure('An unexpected error occurred'), {
        status: 500,
        statusText: 'Error',
      });
      answer('IN_REVIEW', []);
      answer('DONE', []);
      await settle(harness);

      expect(titles('TODO')).toEqual(['Plan']);
      const retry = column('IN_PROGRESS').querySelector<HTMLElement>('[data-testid="retry"]')!;
      retry.click();
      await settle(harness);
      answer('IN_PROGRESS', [aTeamTask({ id: 'b', title: 'Build', status: 'IN_PROGRESS' })]);
      await settle(harness);
      expect(titles('IN_PROGRESS')).toEqual(['Build']);
    });
  });
});
