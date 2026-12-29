import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../../core/session/session';
import { aPage, aTask, aUser, failure, success } from '../../core/testing/api-fixtures';
import { TaskList } from './task-list';

async function setup(url = '/tasks') {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'tasks', component: TaskList }], withComponentInputBinding()),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  TestBed.inject(Session).signIn(aUser);
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, TaskList);
  const el = harness.routeNativeElement as HTMLElement;
  return { harness, http, el, router: TestBed.inject(Router) };
}

/** The request the list made. Matches on the params, whatever their order. */
function listRequest(http: HttpTestingController, params: Record<string, string>) {
  return http.expectOne(
    (req) =>
      req.url === '/api/tasks' &&
      req.params.keys().length === Object.keys(params).length &&
      Object.entries(params).every(([k, v]) => req.params.get(k) === v),
  );
}

const DEFAULTS = { sort: 'createdAt,desc', page: '0', size: '20' };

/**
 * Lets a navigation and the resource finish, then renders. `whenStable()` would wait for the open
 * request and hang, so this waits one macrotask instead.
 */
async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

function select(el: HTMLElement, id: string, value: string) {
  const field = el.querySelector<HTMLSelectElement>(`#${id}`)!;
  field.value = value;
  field.dispatchEvent(new Event('change'));
}

function rows(el: HTMLElement) {
  return Array.from(el.querySelectorAll('[data-testid="task"]'));
}

describe('TaskList', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  describe('the URL and the request', () => {
    it('asks for newest first, 20 per page, when the URL has no query', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      expect(rows(el)).toHaveLength(1);
    });

    it('turns the query string into the request', async () => {
      const { harness, http } = await setup(
        '/tasks?status=TODO&priority=HIGH&sort=dueDate,asc&page=1',
      );
      listRequest(http, {
        status: 'TODO',
        priority: 'HIGH',
        sort: 'dueDate,asc',
        page: '1',
        size: '20',
      }).flush(success(aPage([aTask()], { page: 1, totalPages: 2 })));
      await settle(harness);
    });

    it('ignores values the API would reject', async () => {
      const { harness, http } = await setup('/tasks?status=NOPE&sort=secret,asc&page=-3');
      listRequest(http, DEFAULTS).flush(success(aPage([])));
      await settle(harness);
    });

    it('writes a filter to the URL, and the URL drives the new request', async () => {
      const { harness, http, el, router } = await setup();
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      select(el, 'status', 'IN_PROGRESS');
      await settle(harness);

      expect(router.url).toBe('/tasks?status=IN_PROGRESS');
      listRequest(http, { ...DEFAULTS, status: 'IN_PROGRESS' }).flush(success(aPage([])));
      await settle(harness);
    });

    it('writes a sort to the URL', async () => {
      const { harness, http, el, router } = await setup();
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      select(el, 'sort', 'title,asc');
      await settle(harness);

      expect(router.url).toBe('/tasks?sort=title,asc');
      listRequest(http, { ...DEFAULTS, sort: 'title,asc' }).flush(success(aPage([aTask()])));
      await settle(harness);
    });

    it('goes back to the first page when a filter changes', async () => {
      const { harness, http, el, router } = await setup('/tasks?page=2');
      listRequest(http, { ...DEFAULTS, page: '2' }).flush(
        success(aPage([aTask()], { page: 2, totalPages: 3 })),
      );
      await settle(harness);

      select(el, 'priority', 'LOW');
      await settle(harness);

      expect(router.url).toBe('/tasks?priority=LOW');
      listRequest(http, { ...DEFAULTS, priority: 'LOW' }).flush(success(aPage([])));
      await settle(harness);
    });

    it('pages with Next and Previous', async () => {
      const { harness, http, el, router } = await setup();
      listRequest(http, DEFAULTS).flush(
        success(aPage([aTask()], { totalPages: 2, totalElements: 21 })),
      );
      await settle(harness);

      el.querySelector<HTMLButtonElement>('[data-testid="next"]')!.click();
      await settle(harness);
      expect(router.url).toBe('/tasks?page=1');
      listRequest(http, { ...DEFAULTS, page: '1' }).flush(
        success(aPage([aTask()], { page: 1, totalPages: 2, totalElements: 21 })),
      );
      await settle(harness);

      expect(el.querySelector('[data-testid="next"]')!.hasAttribute('disabled')).toBe(true);
      el.querySelector<HTMLButtonElement>('[data-testid="prev"]')!.click();
      await settle(harness);
      expect(router.url).toBe('/tasks');
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()], { totalPages: 2 })));
      await settle(harness);
    });
  });

  describe('states', () => {
    it('shows loading, then the rows', async () => {
      const { harness, http, el } = await setup();
      harness.detectChanges();
      expect(el.querySelector('[data-testid="loading"]')).not.toBeNull();

      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      expect(el.querySelector('[data-testid="loading"]')).toBeNull();
      expect(rows(el)).toHaveLength(1);
    });

    it('announces the result in a short line, and does not make the whole list a live region', async () => {
      const { harness, http, el } = await setup();
      harness.detectChanges();
      const announce = () => el.querySelector('[data-testid="announce"]')!.textContent.trim();
      expect(announce()).toBe('Loading your tasks…');

      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      expect(announce()).toBe('1 task, page 1 of 1');
      expect(el.querySelector('[data-testid="loading"]')).toBeNull();
      expect(el.querySelector('ul')!.closest('[aria-live]')).toBeNull();
    });

    it('shows the error with a retry that asks again', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(failure('The server had a problem.'), {
        status: 500,
        statusText: 'Server Error',
      });
      await settle(harness);

      expect(el.querySelector('[role="alert"]')!.textContent).toContain(
        'The server had a problem.',
      );

      el.querySelector<HTMLButtonElement>('[data-testid="retry"]')!.click();
      await settle(harness);
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      expect(el.querySelector('[role="alert"]')).toBeNull();
      expect(rows(el)).toHaveLength(1);
    });

    it('says there are no tasks yet when nothing is filtered', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(success(aPage([])));
      await settle(harness);

      const text = el.querySelector('[data-testid="empty"]')!.textContent!;
      expect(text).toContain('Nothing here. Suspicious.');
      expect(text).toContain('No tasks yet');
      expect(el.querySelector('[data-testid="clear"]')).toBeNull();
    });

    it('offers the first page when the page is past the end', async () => {
      const { harness, http, el, router } = await setup('/tasks?page=9');
      listRequest(http, { ...DEFAULTS, page: '9' }).flush(
        success(aPage([], { page: 9, totalPages: 1, totalElements: 3 })),
      );
      await settle(harness);

      const text = el.querySelector('[data-testid="empty"]')!.textContent!;
      expect(text).not.toContain('No tasks yet');

      el.querySelector<HTMLButtonElement>('[data-testid="first-page"]')!.click();
      await settle(harness);
      expect(router.url).toBe('/tasks');
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);
    });

    it('says nothing matches when a filter is on, and clears it', async () => {
      const { harness, http, el, router } = await setup('/tasks?status=IN_PROGRESS');
      listRequest(http, { ...DEFAULTS, status: 'IN_PROGRESS' }).flush(success(aPage([])));
      await settle(harness);

      const text = el.querySelector('[data-testid="empty"]')!.textContent!;
      expect(text).toContain('Nothing here. Suspicious.');
      expect(text).toContain('No tasks match these filters.');

      el.querySelector<HTMLButtonElement>('[data-testid="clear"]')!.click();
      await settle(harness);
      expect(router.url).toBe('/tasks');
      listRequest(http, DEFAULTS).flush(success(aPage([])));
      await settle(harness);
    });
  });

  describe('rows', () => {
    it('shows only the title and two icon buttons, and keeps the details in the popover', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(
        success(aPage([aTask({ title: 'Fix login', dueDate: '2026-12-31', priority: 'HIGH' })])),
      );
      await settle(harness);

      const [row] = rows(el);
      const visible = Array.from(row.children).filter((child) => !child.hasAttribute('hidden'));
      expect(row.querySelector('[data-testid="details"]')!.getAttribute('aria-label')).toBe(
        'Details: Fix login',
      );
      expect(row.querySelector('[data-testid="actions"]')!.getAttribute('aria-label')).toBe(
        'Actions: Fix login',
      );
      expect(row.querySelectorAll('button.btn-icon')).toHaveLength(2);
      expect(visible).toHaveLength(3);
      expect(row.querySelector('[data-testid="popover"]')!.hasAttribute('hidden')).toBe(true);
    });

    it('puts the status, priority and due date in the details box', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(
        success(aPage([aTask({ dueDate: '2026-12-31', priority: 'HIGH', status: 'IN_PROGRESS' })])),
      );
      await settle(harness);

      const trigger = el.querySelector<HTMLButtonElement>('[data-testid="details"]')!;
      trigger.click();
      await settle(harness);

      const box = el.querySelector('[data-testid="popover"]')!;
      expect(box.hasAttribute('hidden')).toBe(false);
      expect(box.querySelector('[data-testid="status"]')!.textContent).toContain('In progress');
      expect(box.querySelector('[data-testid="priority"]')!.textContent).toContain('High');
      expect(box.querySelector('[data-testid="due"]')!.textContent).toContain('Dec 31, 2026');
    });

    it('marks an overdue task with a red dot and a red due date, and others not', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(
        success(
          aPage([
            aTask({ id: 'a', dueDate: '2000-01-01' }),
            aTask({ id: 'b', dueDate: '2000-01-01', status: 'DONE' }),
            aTask({ id: 'c', dueDate: '2999-01-01' }),
          ]),
        ),
      );
      await settle(harness);

      const dots = rows(el).map((r) => r.querySelector('[data-testid="overdue-dot"]') !== null);
      const overdue = Array.from(el.querySelectorAll('[data-testid="due"]')).map((d) =>
        d.getAttribute('data-overdue'),
      );
      expect(dots).toEqual([true, false, false]);
      expect(overdue).toEqual(['true', 'false', 'false']);
    });

    it('has no Done choice in the status filter', async () => {
      const { harness, http, el } = await setup();
      listRequest(http, DEFAULTS).flush(success(aPage([aTask()])));
      await settle(harness);

      const values = Array.from(el.querySelectorAll<HTMLOptionElement>('#status option')).map(
        (o) => o.value,
      );
      expect(values).toEqual(['', 'TODO', 'IN_PROGRESS']);
    });

    it('ignores status=DONE in the URL', async () => {
      const { harness, http } = await setup('/tasks?status=DONE');
      listRequest(http, DEFAULTS).flush(success(aPage([])));
      await settle(harness);
    });
  });
});
