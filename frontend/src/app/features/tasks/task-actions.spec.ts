import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Task } from '../../core/api/api-types';
import { Connection } from '../../core/api/connection';
import { Session } from '../../core/session/session';
import { aPage, aTask, aUser, failure, success } from '../../core/testing/api-fixtures';
import { shimDialog } from '../../core/testing/dialog-shim';
import { alerts, submitForm, type } from '../../core/testing/form-helpers';
import { taskRoutes } from './tasks.routes';

const ID = aTask().id;

/** Lets navigations, lazy components and resources finish. `whenStable()` would hang on an open request. */
async function settle(harness: RouterTestingHarness) {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
    harness.detectChanges();
  }
}

async function setup(url = '/tasks', tasks: Task[] = [aTask()]) {
  shimDialog();
  // Loaded up front, so a navigation does not wait for the lazy chunk for an unknown number of ticks.
  await Promise.all([import('./task-list'), import('./task-dialog')]);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'tasks', children: taskRoutes }], withComponentInputBinding()),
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

  const list = () => http.expectOne((req) => req.method === 'GET' && req.url === '/api/tasks');
  const answerList = async (page = tasks) => {
    list().flush(success(aPage(page)));
    await settle(harness);
  };
  const $ = <T extends HTMLElement = HTMLElement>(selector: string) =>
    el.querySelector<T>(selector);
  const byId = (testId: string) => $<HTMLButtonElement>(`[data-testid="${testId}"]`)!;
  const click = async (testId: string) => {
    byId(testId).click();
    await settle(harness);
  };

  await settle(harness);
  await answerList();
  return { harness, http, el, router, list, answerList, $, byId, click };
}

/** The list has a form of its own, so the submit has to name the dialog's. */
function submitDialog(el: HTMLElement) {
  submitForm(el.querySelector('dialog')!);
}

function bad(status: number) {
  return { status, statusText: 'Error' };
}

describe('task actions', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  describe('the dialog and the route', () => {
    it('opens from New task and closes back to the list with its filters', async () => {
      const { el, router, click, $ } = await setup('/tasks?status=TODO');

      await click('new');
      expect(router.url).toBe('/tasks/new?status=TODO');
      expect($('dialog')!.hasAttribute('open')).toBe(true);
      expect(el.querySelector('#task-status')).toBeNull();

      await click('close');
      expect(router.url).toBe('/tasks?status=TODO');
      expect($('dialog')).toBeNull();
    });

    it('closes on Escape and gives focus back to what opened it', async () => {
      const { harness, router, byId, $ } = await setup();
      byId('edit').focus();
      byId('edit').click();
      await settle(harness);
      TestBed.inject(HttpTestingController).expectOne(`/api/tasks/${ID}`).flush(success(aTask()));
      await settle(harness);
      expect(document.activeElement).toBe($('#title'));

      const escape = new Event('cancel', { cancelable: true });
      $('dialog')!.dispatchEvent(escape);
      await settle(harness);

      // Prevented, so the URL and the dialog cannot get out of step.
      expect(escape.defaultPrevented).toBe(true);
      expect(router.url).toBe('/tasks');
      expect($('dialog')).toBeNull();
      expect(document.activeElement).toBe(byId('edit'));
    });
  });

  describe('create', () => {
    it('sends no empty fields, then closes, reloads the list and says so', async () => {
      const { harness, http, el, router, click, answerList, byId } = await setup();
      await click('new');
      type(el, '#title', 'Buy milk');

      submitDialog(el);
      await settle(harness);
      const post = http.expectOne('/api/tasks');
      expect(post.request.method).toBe('POST');
      expect(post.request.body).toEqual({ title: 'Buy milk', priority: 'MEDIUM' });
      post.flush(success(aTask()), { status: 201, statusText: 'Created' });
      await settle(harness);

      expect(router.url).toBe('/tasks');
      await answerList();
      expect(byId('notice').textContent).toContain('Added.');
    });

    it('checks the fields before sending', async () => {
      const { harness, el, click } = await setup();
      await click('new');

      submitDialog(el);
      await settle(harness);
      expect(alerts(el)).toEqual(['Give the task a title.']);

      type(el, '#title', '   ');
      type(el, '#description', 'x'.repeat(2001));
      submitDialog(el);
      await settle(harness);
      expect(alerts(el)).toEqual(['Give the task a title.', 'Use at most 2000 characters.']);

      type(el, '#title', 'x'.repeat(201));
      type(el, '#description', '');
      submitDialog(el);
      await settle(harness);
      expect(alerts(el)).toEqual(['Use at most 200 characters.']);
    });

    it('puts server field errors on their fields and keeps the dialog open', async () => {
      const { harness, http, el, router, click, $ } = await setup();
      await click('new');
      type(el, '#title', 'Buy milk');
      submitDialog(el);
      await settle(harness);

      http
        .expectOne('/api/tasks')
        .flush(failure('Validation failed', { title: 'must not be blank' }), bad(400));
      await settle(harness);

      expect($('#title + app-field-errors')!.textContent).toContain('must not be blank');
      expect(router.url).toBe('/tasks/new');
    });

    it('shows a server failure in the dialog, not also in the shell banner', async () => {
      const { harness, http, el, click, byId } = await setup();
      await click('new');
      type(el, '#title', 'Buy milk');
      submitDialog(el);
      await settle(harness);

      http.expectOne('/api/tasks').flush(failure('Our fault.'), bad(500));
      await settle(harness);

      expect(byId('form-error').textContent).toContain('Our fault.');
      expect(TestBed.inject(Connection).problem()).toBeNull();
    });
  });

  describe('edit', () => {
    const stored = aTask({
      version: 3,
      description: 'Draft first',
      dueDate: '2026-12-31',
      priority: 'HIGH',
      status: 'IN_PROGRESS',
    });

    async function openEdit() {
      const context = await setup('/tasks', [stored]);
      await context.click('edit');
      context.http.expectOne(`/api/tasks/${ID}`).flush(success(stored));
      await settle(context.harness);
      return context;
    }

    it('has no assign control for a personal task, and asks for no members', async () => {
      const { $ } = await openEdit();

      expect($('#task-assignee')).toBeNull();
      expect($('label[for="task-assignee"]')).toBeNull();
      expect($('[data-testid="members-loading"]')).toBeNull();
      // `verify()` in afterEach: no members request was made.
    });

    it('offers In review for a team task only', async () => {
      const options = (el: HTMLElement) =>
        Array.from(el.querySelectorAll<HTMLOptionElement>('#task-status option'), (o) => o.value);

      const personal = await openEdit();
      expect(options(personal.el)).toEqual(['TODO', 'IN_PROGRESS', 'DONE']);
    });

    it('offers In review in the dialog of a team task', async () => {
      const team = aTask({ teamId: 'team-1', status: 'IN_REVIEW' });
      const { harness, http, el, click } = await setup('/tasks', [team]);

      await click('edit');
      http.expectOne(`/api/tasks/${ID}`).flush(success(team));
      await settle(harness);
      http
        .expectOne('/api/teams/team-1/members?size=100')
        .flush(success({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 }));
      await settle(harness);

      const values = Array.from(
        el.querySelectorAll<HTMLOptionElement>('#task-status option'),
        (o) => o.value,
      );
      expect(values).toEqual(['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE']);
      expect(el.querySelector<HTMLSelectElement>('#task-status')!.value).toBe('IN_REVIEW');
    });

    it('fills the form and sends the version it read', async () => {
      const { harness, http, el, router, $, answerList } = await openEdit();
      expect($<HTMLInputElement>('#title')!.value).toBe('Write the report');
      expect($<HTMLSelectElement>('#task-priority')!.value).toBe('HIGH');
      expect($<HTMLSelectElement>('#task-status')!.value).toBe('IN_PROGRESS');
      expect($<HTMLInputElement>('#dueDate')!.value).toBe('2026-12-31');

      type(el, '#description', '');
      submitDialog(el);
      await settle(harness);

      const put = http.expectOne(`/api/tasks/${ID}`);
      expect(put.request.method).toBe('PUT');
      // The cleared description is left out, which is how PUT clears it.
      expect(put.request.body).toEqual({
        title: 'Write the report',
        priority: 'HIGH',
        dueDate: '2026-12-31',
        status: 'IN_PROGRESS',
        version: 3,
      });
      put.flush(success(stored));
      await settle(harness);
      expect(router.url).toBe('/tasks');
      await answerList();
    });

    it('reloads the task on a stale version, and saves with the new one', async () => {
      const { harness, http, el, router, $, byId, answerList } = await openEdit();
      type(el, '#title', 'My change');
      submitDialog(el);
      await settle(harness);

      http.expectOne(`/api/tasks/${ID}`).flush(failure('The task was changed'), bad(409));
      await settle(harness);
      const again = http.expectOne(`/api/tasks/${ID}`);
      expect(again.request.method).toBe('GET');
      again.flush(success({ ...stored, version: 4, title: 'Their change' }));
      await settle(harness);

      expect(byId('form-error').textContent).toContain('changed while you were editing');
      expect($<HTMLInputElement>('#title')!.value).toBe('Their change');
      expect(router.url).toBe(`/tasks/${ID}/edit`);

      submitDialog(el);
      await settle(harness);
      const put = http.expectOne(`/api/tasks/${ID}`);
      expect(put.request.body.version).toBe(4);
      put.flush(success(stored));
      await settle(harness);
      await answerList();
    });

    it.each([404, 400])('says the task is gone on a %i', async (status) => {
      const { harness, http, el, byId } = await setup('/tasks', []);
      await harness.navigateByUrl('/tasks/nope/edit');
      await settle(harness);
      http.expectOne('/api/tasks/nope').flush(failure('Task not found'), bad(status));
      await settle(harness);

      expect(byId('problem').textContent).toContain('This task is gone');
      expect(el.querySelector('dialog form')).toBeNull();
    });

    it('offers to try again when the task could not be loaded', async () => {
      const { harness, http, click, byId, $ } = await setup();
      await click('edit');
      http.expectOne(`/api/tasks/${ID}`).flush(failure('Our fault.'), bad(500));
      await settle(harness);
      expect(byId('problem').textContent).toContain('Our fault.');

      await click('retry');
      http.expectOne(`/api/tasks/${ID}`).flush(success(aTask()));
      await settle(harness);
      expect($('dialog form')).not.toBeNull();
    });

    it('says the task is gone when it disappeared before the save', async () => {
      const { harness, http, el, byId, answerList } = await openEdit();
      submitDialog(el);
      await settle(harness);
      http.expectOne(`/api/tasks/${ID}`).flush(failure('Task not found'), bad(404));
      await settle(harness);

      expect(byId('problem').textContent).toContain('This task is gone');
      await answerList([]);
    });
  });

  describe('a dialog closed while its request is running', () => {
    async function closeWhileDeleting() {
      const context = await setup();
      await context.click('delete');
      await context.click('confirm-delete');
      await context.click('cancel');
      return context;
    }

    it('says on the list that the delete was refused', async () => {
      const { harness, http, byId, answerList } = await closeWhileDeleting();

      http.expectOne(`/api/tasks/${ID}`).flush(failure('Only the owner can delete'), bad(403));
      await settle(harness);

      expect(byId('action-error').textContent).toContain(
        '“Write the report” was not deleted. Only the owner can delete',
      );
      await answerList();
    });

    it('leaves a server failure to the shell banner', async () => {
      const { harness, http, $ } = await closeWhileDeleting();

      http.expectOne(`/api/tasks/${ID}`).flush(failure('Our fault.'), bad(500));
      await settle(harness);

      expect(TestBed.inject(Connection).problem()).toBe('server');
      expect($('[data-testid="action-error"]')).toBeNull();
    });

    it('says on the list that the new task was not added', async () => {
      const { harness, http, el, click, byId, answerList } = await setup();
      await click('new');
      type(el, '#title', 'Buy milk');
      submitDialog(el);
      await settle(harness);
      await click('close');

      http.expectOne('/api/tasks').flush(failure('Validation failed'), bad(400));
      await settle(harness);

      expect(byId('action-error').textContent).toContain(
        '“Buy milk” was not added. Validation failed',
      );
      await answerList();
    });
  });

  describe('quick actions', () => {
    it.each([
      ['TODO', 'start', 'IN_PROGRESS'],
      ['TODO', 'done', 'DONE'],
      ['IN_PROGRESS', 'done', 'DONE'],
      ['DONE', 'reopen', 'TODO'],
      ['IN_REVIEW', 'back', 'IN_PROGRESS'],
      ['IN_REVIEW', 'done', 'DONE'],
    ] as const)('on a %s task, %s sends only the status %s', async (from, button, to) => {
      const { harness, http, click, answerList } = await setup('/tasks', [aTask({ status: from })]);

      await click(button);
      const patch = http.expectOne(`/api/tasks/${ID}/status`);
      expect(patch.request.method).toBe('PATCH');
      expect(patch.request.body).toEqual({ status: to });
      patch.flush(success(aTask({ status: to })));
      await settle(harness);
      await answerList();
    });

    it('offers review on a team task in progress, never on a personal one', async () => {
      const team = await setup('/tasks', [aTask({ status: 'IN_PROGRESS', teamId: 'team-1' })]);
      expect(team.el.querySelector('[data-testid="review"]')).not.toBeNull();

      await team.click('review');
      const patch = team.http.expectOne(`/api/tasks/${ID}/status`);
      expect(patch.request.body).toEqual({ status: 'IN_REVIEW' });
      patch.flush(success(aTask({ status: 'IN_REVIEW', teamId: 'team-1' })));
      await settle(team.harness);
      await team.answerList();
    });

    it('does not offer review on a personal task', async () => {
      const { el } = await setup('/tasks', [aTask({ status: 'IN_PROGRESS' })]);

      expect(el.querySelector('[data-testid="review"]')).toBeNull();
    });

    it('offers only the actions that fit the status', async () => {
      const { el } = await setup('/tasks', [aTask({ status: 'DONE' })]);

      expect(el.querySelector('[data-testid="start"]')).toBeNull();
      expect(el.querySelector('[data-testid="done"]')).toBeNull();
    });

    it('sends one request for a double click', async () => {
      const { harness, http, click, answerList } = await setup();

      await click('done');
      await click('done');
      http.expectOne(`/api/tasks/${ID}/status`).flush(success(aTask()));
      await settle(harness);
      await answerList();
    });

    it('shows why it was refused', async () => {
      const { harness, http, click, byId, answerList } = await setup();

      await click('done');
      http.expectOne(`/api/tasks/${ID}/status`).flush(failure('Task not found'), bad(404));
      await settle(harness);

      expect(byId('action-error').textContent).toContain('Task not found');
      await answerList([]);
    });

    it('reloads again when a change arrives while the list is still reloading', async () => {
      const second = aTask({ id: 'second', title: 'Other' });
      const { harness, http, el, list, answerList } = await setup('/tasks', [aTask(), second]);
      const done = () => el.querySelectorAll<HTMLButtonElement>('[data-testid="done"]');

      done()[0].click();
      await settle(harness);
      http.expectOne(`/api/tasks/${ID}/status`).flush(success(aTask()));
      await settle(harness);
      const stale = list();

      done()[1].click();
      await settle(harness);
      http.expectOne('/api/tasks/second/status').flush(success(second));
      await settle(harness);
      stale.flush(success(aPage([aTask(), second])));
      await settle(harness);

      await answerList([]);
    });
  });

  describe('delete', () => {
    it('asks first, and Keep it sends nothing', async () => {
      const { click, $ } = await setup();

      await click('delete');
      expect($('dialog')!.textContent).toContain('Write the report');

      await click('cancel');
      expect($('dialog')).toBeNull();
    });

    it('deletes after the confirmation, reloads and moves focus to the heading', async () => {
      const { harness, http, click, answerList, byId, $ } = await setup();

      byId('delete').focus();
      await click('delete');
      await click('confirm-delete');
      const request = http.expectOne(`/api/tasks/${ID}`);
      expect(request.request.method).toBe('DELETE');
      request.flush(success());
      await settle(harness);
      await answerList([]);

      expect($('dialog')).toBeNull();
      expect(byId('notice').textContent).toContain('Deleted.');
      expect(document.activeElement).toBe($('h1'));
    });

    it('keeps the dialog open with the reason when it is not allowed', async () => {
      const { harness, http, click, $ } = await setup();

      await click('delete');
      await click('confirm-delete');
      http.expectOne(`/api/tasks/${ID}`).flush(failure('Only the owner can delete'), bad(403));
      await settle(harness);

      expect($('dialog [role="alert"]')!.textContent).toContain('Only the owner can delete');
    });
  });
});
