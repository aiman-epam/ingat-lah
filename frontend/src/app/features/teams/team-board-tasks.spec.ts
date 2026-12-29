import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Task, TaskStatus, Team, TeamMember } from '../../core/api/api-types';
import { Session } from '../../core/session/session';
import { aPage, aTask, aUser, failure, success } from '../../core/testing/api-fixtures';
import { shimDialog } from '../../core/testing/dialog-shim';
import { submitForm, type } from '../../core/testing/form-helpers';

const TEAM: Team = {
  id: 'team-1',
  name: 'Project Kancil',
  description: null,
  role: 'MEMBER',
  createdAt: '2026-12-20T02:00:00Z',
};
const SITI = { id: 'u-siti', fullName: 'Siti Aminah' };
const BUDI = { id: 'u-budi', fullName: 'Budi Hartono' };
const MEMBERS: TeamMember[] = [SITI, BUDI].map((user) => ({
  user,
  role: 'MEMBER',
  joinedAt: '2026-12-20T02:00:00Z',
}));
const STATUS_ORDER: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'];
const BOARD = '/teams/team-1/board';

function aTeamTask(overrides: Partial<Task> = {}): Task {
  return aTask({ id: 'task-1', teamId: 'team-1', title: 'Plan', version: 4, ...overrides });
}

/** Lets navigations, lazy components and resources finish. `whenStable()` would hang on an open request. */
async function settle(harness: RouterTestingHarness) {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
    harness.detectChanges();
  }
}

async function setup(url = BOARD, tasks: Partial<Record<TaskStatus, Task[]>> = {}) {
  shimDialog();
  // Loaded up front, so a navigation does not wait for the lazy chunk for an unknown number of ticks.
  await Promise.all([import('./team-board'), import('../tasks/task-dialog')]);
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
  await harness.navigateByUrl(url);
  const el = harness.routeNativeElement as HTMLElement;
  // Focus only works on elements that are in the document.
  document.body.append(harness.fixture.nativeElement);
  const router = TestBed.inject(Router);

  const columnRequest = (status: TaskStatus, sort = 'priority,desc') =>
    http.expectOne(
      (req) =>
        req.url === '/api/tasks' &&
        req.params.get('status') === status &&
        req.params.get('teamId') === 'team-1' &&
        req.params.get('sort') === sort,
    );
  /** The four columns, each with the tasks given. */
  const answerColumns = async (
    content: Partial<Record<TaskStatus, Task[]>> = tasks,
    sort = 'priority,desc',
  ) => {
    for (const status of STATUS_ORDER) {
      columnRequest(status, sort).flush(success(aPage(content[status] ?? [])));
    }
    await settle(harness);
  };
  const $ = <T extends HTMLElement = HTMLElement>(selector: string) =>
    el.querySelector<T>(selector);
  const byId = (testId: string) => $<HTMLElement>(`[data-testid="${testId}"]`)!;
  const click = async (testId: string) => {
    byId(testId).click();
    await settle(harness);
  };
  const submitDialog = async () => {
    submitForm(el.querySelector('dialog')!);
    await settle(harness);
  };
  const answerMembers = async (members = MEMBERS) => {
    http.expectOne('/api/teams/team-1/members?size=100').flush(
      success({
        content: members,
        page: 0,
        size: 100,
        totalElements: members.length,
        totalPages: 1,
      }),
    );
    await settle(harness);
  };
  /** Opens the edit dialog of the card, with the task as the server holds it. */
  const openEdit = async (task: Task) => {
    await click('edit');
    http.expectOne(`/api/tasks/${task.id}`).flush(success(task));
    await settle(harness);
    await answerMembers();
  };
  const choose = async (id: string, value: string) => {
    const field = $<HTMLSelectElement>(id)!;
    field.value = value;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    field.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(harness);
  };

  http.expectOne('/api/teams/team-1').flush(success(TEAM));
  await answerColumns(tasks, url.includes('dueDate') ? 'dueDate,asc' : 'priority,desc');
  return {
    harness,
    http,
    el,
    router,
    $,
    byId,
    click,
    submitDialog,
    answerColumns,
    answerMembers,
    openEdit,
    choose,
  };
}

describe('adding and editing on the team board', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  describe('a new task', () => {
    it('opens over the board, and Cancel returns to it with the sort', async () => {
      const { el, router, click, $ } = await setup(`${BOARD}?sort=dueDate,asc`);

      await click('new');
      expect(router.url).toBe(`${BOARD}/new?sort=dueDate,asc`);
      expect($('dialog')!.hasAttribute('open')).toBe(true);
      expect(el.querySelector('[data-testid="column-TODO"]')).not.toBeNull();
      expect(el.querySelector('#task-assignee')).toBeNull();

      await click('close');
      expect(router.url).toBe(`${BOARD}?sort=dueDate,asc`);
      expect($('dialog')).toBeNull();
    });

    it('goes to the team, then the board shows it', async () => {
      const { harness, http, router, byId, click, submitDialog, answerColumns } = await setup();
      await click('new');
      type(document.body, '#title', 'Write the plan');

      await submitDialog();
      const post = http.expectOne({ method: 'POST', url: '/api/tasks' });
      expect(post.request.body).toEqual({
        title: 'Write the plan',
        priority: 'MEDIUM',
        teamId: 'team-1',
      });
      post.flush(success(aTeamTask({ title: 'Write the plan' })), {
        status: 201,
        statusText: 'Created',
      });
      await settle(harness);

      expect(router.url).toBe(BOARD);
      await answerColumns({ TODO: [aTeamTask({ title: 'Write the plan' })] });
      expect(byId('notice').textContent).toContain('Added. Future you has been told.');
      expect(byId('column-TODO').textContent).toContain('Write the plan');
    });

    it('shows a refusal in the dialog and keeps it open', async () => {
      const { harness, http, router, byId, click, submitDialog } = await setup();
      await click('new');
      type(document.body, '#title', 'Write the plan');

      await submitDialog();
      http
        .expectOne({ method: 'POST', url: '/api/tasks' })
        .flush(failure('Team not found'), { status: 404, statusText: 'Not Found' });
      await settle(harness);

      expect(byId('form-error').textContent).toContain('Team not found');
      expect(router.url).toBe(`${BOARD}/new`);
    });
  });

  describe('editing', () => {
    const plan = aTeamTask({ assignee: SITI });

    it('opens from the card, fills the form and returns to the board when saved', async () => {
      const { harness, http, router, byId, $, openEdit, submitDialog, answerColumns } = await setup(
        BOARD,
        { TODO: [plan] },
      );

      await openEdit(plan);
      expect(router.url).toBe(`${BOARD}/task-1/edit`);
      expect($<HTMLInputElement>('#title')!.value).toBe('Plan');

      type(document.body, '#title', 'Plan the launch');
      await submitDialog();
      const put = http.expectOne('/api/tasks/task-1');
      expect(put.request.method).toBe('PUT');
      expect(put.request.body.title).toBe('Plan the launch');
      expect(put.request.body.version).toBe(4);
      put.flush(success(aTeamTask({ title: 'Plan the launch', version: 5 })));
      await settle(harness);

      // The assignee did not change: nothing to assign.
      expect(router.url).toBe(BOARD);
      await answerColumns({ TODO: [aTeamTask({ title: 'Plan the launch', assignee: SITI })] });
      expect(byId('notice').textContent).toContain('Saved. Much better.');
      expect(byId('column-TODO').textContent).toContain('Plan the launch');
    });

    it('keeps the sort when it opens and when it closes', async () => {
      const { router, openEdit, click } = await setup(`${BOARD}?sort=dueDate,asc`, {
        TODO: [plan],
      });

      await openEdit(plan);
      expect(router.url).toBe(`${BOARD}/task-1/edit?sort=dueDate,asc`);

      await click('close');
      expect(router.url).toBe(`${BOARD}?sort=dueDate,asc`);
    });

    it('lists the members, with the assignee chosen', async () => {
      const { $, openEdit } = await setup(BOARD, { TODO: [plan] });

      await openEdit(plan);

      const values = Array.from($('#task-assignee')!.querySelectorAll('option'), (o) => o.value);
      expect(values).toEqual(['u-siti', 'u-budi']);
      expect($<HTMLSelectElement>('#task-assignee')!.value).toBe('u-siti');
    });

    it('saves first, then assigns, and the board shows who', async () => {
      const { harness, http, router, byId, openEdit, choose, submitDialog, answerColumns } =
        await setup(BOARD, { TODO: [plan] });
      await openEdit(plan);

      await choose('#task-assignee', 'u-budi');
      await submitDialog();
      const put = http.expectOne('/api/tasks/task-1');
      expect(put.request.method).toBe('PUT');
      // Not yet: the assignment changes the version, so it must come after the save.
      http.expectNone('/api/tasks/task-1/assignee');
      put.flush(success(aTeamTask({ version: 5 })));
      await settle(harness);
      const assign = http.expectOne('/api/tasks/task-1/assignee');
      expect(assign.request.method).toBe('PUT');
      expect(assign.request.body).toEqual({ assigneeId: 'u-budi' });
      assign.flush(success(aTeamTask({ version: 6, assignee: BUDI })));
      await settle(harness);

      expect(router.url).toBe(BOARD);
      await answerColumns({ TODO: [aTeamTask({ version: 6, assignee: BUDI })] });
      expect(byId('column-TODO').textContent).toContain('Budi Hartono');
    });

    it('says the save went through when the assignment fails, and stays open', async () => {
      const { harness, http, router, byId, openEdit, choose, submitDialog, answerColumns } =
        await setup(BOARD, { TODO: [plan] });
      await openEdit(plan);

      await choose('#task-assignee', 'u-budi');
      await submitDialog();
      http.expectOne('/api/tasks/task-1').flush(success(aTeamTask({ version: 5 })));
      await settle(harness);
      http
        .expectOne('/api/tasks/task-1/assignee')
        .flush(failure('The assignee must be a member of the team'), {
          status: 400,
          statusText: 'Bad Request',
        });
      await settle(harness);

      expect(byId('form-error').textContent).toContain(
        'Saved, but the assignee was not changed: The assignee must be a member of the team',
      );
      expect(router.url).toBe(`${BOARD}/task-1/edit`);
      // The save changed the task: the dialog loads it again, and so does the board.
      http.expectOne('/api/tasks/task-1').flush(success(aTeamTask({ version: 5, assignee: SITI })));
      await settle(harness);
      await answerColumns({ TODO: [aTeamTask({ version: 5, assignee: SITI })] });
    });

    it('offers Unassigned for a task nobody holds, and assigns nothing if left', async () => {
      const orphan = aTeamTask({ assignee: null });
      const { harness, http, router, $, openEdit, submitDialog, answerColumns } = await setup(
        BOARD,
        { TODO: [orphan] },
      );
      await openEdit(orphan);

      const values = Array.from($('#task-assignee')!.querySelectorAll('option'), (o) => o.value);
      expect(values).toEqual(['', 'u-siti', 'u-budi']);
      expect($<HTMLSelectElement>('#task-assignee')!.value).toBe('');

      await submitDialog();
      http.expectOne('/api/tasks/task-1').flush(success(aTeamTask({ version: 5 })));
      await settle(harness);

      // `verify()` in afterEach: no assignment was sent.
      expect(router.url).toBe(BOARD);
      await answerColumns({ TODO: [orphan] });
    });

    it('sends no assignment when the assignee was not changed', async () => {
      const { harness, http, router, openEdit, submitDialog, answerColumns } = await setup(BOARD, {
        TODO: [plan],
      });
      await openEdit(plan);

      await submitDialog();
      const put = http.expectOne('/api/tasks/task-1');
      expect(put.request.method).toBe('PUT');
      put.flush(success(aTeamTask({ version: 5 })));
      await settle(harness);

      expect(http.match('/api/tasks/task-1/assignee')).toHaveLength(0);
      expect(router.url).toBe(BOARD);
      await answerColumns({ TODO: [plan] });
    });

    it('offers a retry when the members did not load', async () => {
      const { harness, http, byId, $, click } = await setup(BOARD, { TODO: [plan] });
      await click('edit');
      http.expectOne('/api/tasks/task-1').flush(success(plan));
      await settle(harness);
      http
        .expectOne('/api/teams/team-1/members?size=100')
        .flush(failure('An unexpected error occurred'), { status: 500, statusText: 'Error' });
      await settle(harness);

      expect(byId('members-error')).not.toBeNull();
      expect($('#task-assignee')).toBeNull();

      await click('members-retry');
      http
        .expectOne('/api/teams/team-1/members?size=100')
        .flush(success({ content: MEMBERS, page: 0, size: 100, totalElements: 2, totalPages: 1 }));
      await settle(harness);
      expect($('#task-assignee')).not.toBeNull();
    });
  });
});
