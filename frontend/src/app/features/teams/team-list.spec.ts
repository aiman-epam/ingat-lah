import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Page, Team } from '../../core/api/api-types';
import { failure, success } from '../../core/testing/api-fixtures';
import { alerts, submitForm, type } from '../../core/testing/form-helpers';
import { TeamList } from './team-list';

function aTeam(overrides: Partial<Team> = {}): Team {
  return {
    id: 'team-1',
    name: 'Project Kancil',
    description: null,
    role: 'LEADER',
    createdAt: '2026-12-20T02:00:00Z',
    ...overrides,
  };
}

function aTeamPage(content: Team[], overrides: Partial<Page<Team>> = {}): Page<Team> {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length ? 1 : 0,
    ...overrides,
  };
}

const INVITE = { token: 'a-code_123', expiresAt: '2026-12-30T02:00:00Z' };
const LINK = `${location.origin}/join#a-code_123`;

/** Lets a navigation and the resource finish, then renders. `whenStable()` would hang on an open request. */
async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

async function setup(url = '/teams') {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'teams', component: TeamList }], withComponentInputBinding()),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, TeamList);
  const el = harness.routeNativeElement as HTMLElement;
  // Focus only works on elements that are in the document.
  document.body.append(harness.fixture.nativeElement);

  const listRequest = (page = '0') =>
    http.expectOne(
      (req) =>
        req.method === 'GET' &&
        req.url === '/api/teams' &&
        req.params.get('page') === page &&
        req.params.get('size') === '20',
    );
  const list = async (teams: Team[], overrides: Partial<Page<Team>> = {}, page = '0') => {
    listRequest(page).flush(success(aTeamPage(teams, overrides)));
    await settle(harness);
  };
  const byId = (testId: string) => el.querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const all = (testId: string) =>
    Array.from(el.querySelectorAll<HTMLElement>(`[data-testid="${testId}"]`));
  const click = async (testId: string) => {
    byId(testId)!.click();
    await settle(harness);
  };
  const create = async (name: string) => {
    type(el, '#name', name);
    submitForm(el);
    await settle(harness);
  };
  const linkInput = () => el.querySelector<HTMLInputElement>('[id="invite-team-1"]');
  const invite = async () => {
    await click('invite');
    const request = http.expectOne('/api/teams/team-1/invite');
    expect(request.request.method).toBe('POST');
    request.flush(success(INVITE));
    await settle(harness);
  };

  return {
    harness,
    http,
    el,
    router: TestBed.inject(Router),
    listRequest,
    list,
    byId,
    all,
    click,
    create,
    linkInput,
    invite,
  };
}

/** jsdom has no clipboard. */
function stubClipboard(writeText: (text: string) => Promise<void>) {
  const spy = vi.fn(writeText);
  Object.defineProperty(navigator, 'clipboard', {
    value: { writeText: spy },
    configurable: true,
  });
  return spy;
}

describe('TeamList', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    Reflect.deleteProperty(navigator, 'clipboard');
    document.body.innerHTML = '';
  });

  it('shows loading, then each team with the role in it', async () => {
    const { byId, all, list } = await setup();
    expect(byId('loading')!.textContent).toContain('Loading your teams');

    await list([aTeam(), aTeam({ id: 'team-2', name: 'Night shift', role: 'MEMBER' })]);

    const rows = all('team');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Project Kancil');
    expect(rows[0].textContent).toContain('Leader');
    expect(rows[1].textContent).toContain('Night shift');
    expect(rows[1].textContent).toContain('Member');
    expect(byId('announce')!.textContent).toContain('2 teams, page 1 of 1');
  });

  it('links each team to its dashboard', async () => {
    const { all, list } = await setup();
    await list([aTeam(), aTeam({ id: 'team-2', role: 'MEMBER' })]);

    const hrefs = all('open').map((a) => a.getAttribute('href'));
    expect(hrefs).toEqual(['/teams/team-1', '/teams/team-2']);
  });

  it('offers an invite link to the leader only', async () => {
    const { all, list } = await setup();
    await list([aTeam(), aTeam({ id: 'team-2', role: 'MEMBER' })]);

    const rows = all('team');
    expect(rows[0].querySelector('[data-testid="invite"]')).not.toBeNull();
    expect(rows[1].querySelector('[data-testid="invite"]')).toBeNull();
  });

  it('says there are no teams yet', async () => {
    const { byId, list } = await setup();
    await list([]);

    expect(byId('empty')!.textContent).toContain('No teams yet');
  });

  it('shows why the list did not load, and tries again', async () => {
    const { harness, el, byId, click, listRequest, list } = await setup();
    listRequest().flush(failure('An unexpected error occurred'), {
      status: 500,
      statusText: 'Server Error',
    });
    await settle(harness);
    expect(alerts(el)[0]).toContain('An unexpected error occurred');

    await click('retry');
    await list([aTeam()]);
    expect(byId('team')!.textContent).toContain('Project Kancil');
  });

  it('keeps the page in the URL', async () => {
    const { harness, router, byId, click, list } = await setup();
    await list([aTeam()], { totalElements: 21, totalPages: 2 });
    expect(byId('page-info')!.textContent).toContain('21 teams');

    await click('next');
    expect(router.url).toBe('/teams?page=1');
    await list([aTeam({ id: 'team-21' })], { page: 1, totalPages: 2 }, '1');
    await settle(harness);
  });

  it('offers the first page from a page past the end', async () => {
    const { router, click, list } = await setup('/teams?page=5');
    await list([], { page: 5, totalElements: 1, totalPages: 1 }, '5');

    await click('first-page');
    expect(router.url).toBe('/teams');
    await list([aTeam()]);
  });

  it('creates a team, then clears the form and loads the list again', async () => {
    const { harness, http, el, byId, create, list } = await setup();
    await list([]);

    await create('  Project Kancil  ');
    const request = http.expectOne({ method: 'POST', url: '/api/teams' });
    expect(request.request.body).toEqual({ name: 'Project Kancil' });
    request.flush(success(aTeam()), { status: 201, statusText: 'Created' });
    await settle(harness);
    await list([aTeam()]);

    expect(byId('team')!.textContent).toContain('Leader');
    expect(byId('notice')!.textContent).toContain('Project Kancil is ready');
    expect(el.querySelector<HTMLInputElement>('#name')!.value).toBe('');
    expect(alerts(el)).toEqual([]);
  });

  it('sends a trimmed description, leaves a blank one out, and clears both fields', async () => {
    const { harness, http, el, create, list } = await setup();
    await list([]);

    type(el, '#description', '  We ship things  ');
    await create('Kancil');
    const withText = http.expectOne({ method: 'POST', url: '/api/teams' });
    expect(withText.request.body).toEqual({ name: 'Kancil', description: 'We ship things' });
    withText.flush(success(aTeam()), { status: 201, statusText: 'Created' });
    await settle(harness);
    await list([aTeam()]);
    expect(el.querySelector<HTMLTextAreaElement>('#description')!.value).toBe('');

    type(el, '#description', '   ');
    await create('Second');
    const blank = http.expectOne({ method: 'POST', url: '/api/teams' });
    expect(blank.request.body).toEqual({ name: 'Second' });
    blank.flush(success(aTeam()), { status: 201, statusText: 'Created' });
    await settle(harness);
    await list([aTeam()]);
  });

  it('checks the description length before asking the API', async () => {
    const { el, create, list } = await setup();
    await list([]);

    type(el, '#description', 'x'.repeat(501));
    await create('Kancil');
    expect(alerts(el)).toContain('Keep the description to 500 characters.');
    // `verify()` in afterEach: no request was made.
  });

  it("puts the API's message on the description field", async () => {
    const { harness, http, el, create, list } = await setup();
    await list([]);

    type(el, '#description', 'Hello');
    await create('Kancil');
    http
      .expectOne({ method: 'POST', url: '/api/teams' })
      .flush(failure('Validation failed', { description: 'size must be between 0 and 500' }), {
        status: 400,
        statusText: 'Bad Request',
      });
    await settle(harness);

    expect(alerts(el)).toEqual(['size must be between 0 and 500']);
    expect(el.querySelector<HTMLTextAreaElement>('#description')!.value).toBe('Hello');
  });

  it('does not call the emptied field an error once the person moves on', async () => {
    const { harness, http, el, byId, create, list } = await setup();
    await list([]);
    el.querySelector<HTMLInputElement>('#name')!.focus();

    await create('Project Kancil');
    http.expectOne({ method: 'POST', url: '/api/teams' }).flush(success(aTeam()));
    await settle(harness);
    await list([aTeam()]);
    byId('invite')!.focus();
    await settle(harness);

    expect(alerts(el)).toEqual([]);
  });

  it('checks the name before asking the API', async () => {
    const { el, create, list } = await setup();
    await list([]);

    await create('');
    expect(alerts(el)).toContain('Give the team a name.');
    await create('   ');
    expect(alerts(el)).toContain('Give the team a name.');
    await create('x'.repeat(101));
    expect(alerts(el)).toContain('Keep the name to 100 characters.');
    // `verify()` in afterEach: none of these made a request.
  });

  it("puts the API's message on the name field and keeps the typed name", async () => {
    const { harness, http, el, byId, create, list } = await setup();
    await list([]);

    await create('Kancil');
    http
      .expectOne({ method: 'POST', url: '/api/teams' })
      .flush(failure('Validation failed', { name: 'must not be blank' }), {
        status: 400,
        statusText: 'Bad Request',
      });
    await settle(harness);

    expect(alerts(el)).toEqual(['must not be blank']);
    expect(el.querySelector<HTMLInputElement>('#name')!.value).toBe('Kancil');
    expect(byId('action-error')).toBeNull();
  });

  it('leaves a lost connection and a server error to the shell banner', async () => {
    const { harness, http, byId, create, click, list } = await setup();
    await list([aTeam()]);

    await create('Kancil');
    http.expectOne({ method: 'POST', url: '/api/teams' }).error(new ProgressEvent('error'));
    await settle(harness);
    expect(byId('action-error')).toBeNull();

    await click('invite');
    http
      .expectOne('/api/teams/team-1/invite')
      .flush(failure('An unexpected error occurred'), { status: 500, statusText: 'Server Error' });
    await settle(harness);
    expect(byId('action-error')).toBeNull();
  });

  it('says why the API refused a new team', async () => {
    const { harness, http, byId, create, list } = await setup();
    await list([]);

    await create('Kancil');
    http
      .expectOne({ method: 'POST', url: '/api/teams' })
      .flush(failure('Invalid or missing CSRF token'), { status: 403, statusText: 'Forbidden' });
    await settle(harness);

    expect(byId('action-error')!.textContent).toContain('Invalid or missing CSRF token');
  });

  it('creates once while a create is running, and keeps what is typed meanwhile', async () => {
    const { harness, http, el, byId, create, list } = await setup();
    await list([]);

    await create('Alpha');
    // Not `disabled`, which would drop keyboard focus.
    expect((byId('create') as HTMLButtonElement).disabled).toBe(false);
    expect(byId('create')!.getAttribute('aria-disabled')).toBe('true');
    await create('Beta');
    // The second press must not mark the button ready while the first request is still running.
    expect(byId('create')!.getAttribute('aria-disabled')).toBe('true');
    // `expectOne` fails when there are two.
    http.expectOne({ method: 'POST', url: '/api/teams' }).flush(success(aTeam({ name: 'Alpha' })));
    await settle(harness);
    await list([aTeam({ name: 'Alpha' })]);

    expect(el.querySelector<HTMLInputElement>('#name')!.value).toBe('Beta');
  });

  it('shows the new link with the code after the #, and selects it', async () => {
    const { el, byId, linkInput, invite, list } = await setup();
    await list([aTeam()]);
    expect(el.querySelector('#invite-hint')!.textContent).toContain('replaces the old one');

    await invite();

    expect(linkInput()!.value).toBe(LINK);
    expect(document.activeElement).toBe(linkInput());
    expect(byId('invite-panel')!.textContent).toContain('shown only once');
    expect(byId('invite')!.textContent).toContain('Make a new link');
  });

  it('copies the link', async () => {
    const writeText = stubClipboard(() => Promise.resolve());
    const { byId, click, invite, list } = await setup();
    await list([aTeam()]);
    await invite();

    await click('copy');

    expect(writeText).toHaveBeenCalledWith(LINK);
    expect(byId('copy-status')!.textContent).toContain('Copied.');
  });

  it('selects the link when the browser will not copy it', async () => {
    stubClipboard(() => Promise.reject(new Error('denied')));
    const { byId, click, linkInput, invite, list } = await setup();
    await list([aTeam()]);
    await invite();
    linkInput()!.blur();

    await click('copy');

    expect(byId('copy-status')!.textContent).toContain('Could not copy');
    expect(document.activeElement).toBe(linkInput());
  });

  it('makes one link at a time for a team', async () => {
    const { harness, http, click, linkInput, list } = await setup();
    await list([aTeam()]);

    await click('invite');
    await click('invite');
    // `expectOne` fails when there are two.
    http.expectOne('/api/teams/team-1/invite').flush(success(INVITE));
    await settle(harness);

    expect(linkInput()!.value).toBe(LINK);
  });

  it('drops the link and reloads when the person no longer leads the team', async () => {
    const { harness, http, byId, click, create, invite, list } = await setup();
    await list([aTeam()]);
    await invite();

    await click('invite');
    http.expectOne('/api/teams/team-1/invite').flush(failure('Only the team leader can do this'), {
      status: 403,
      statusText: 'Forbidden',
    });
    await settle(harness);
    expect(byId('action-error')!.textContent).toContain('Only the team leader can do this');
    await list([aTeam({ role: 'MEMBER' })]);

    expect(byId('invite-panel')).toBeNull();
    expect(byId('invite')).toBeNull();

    // Leader again later: the old link may be dead, so it does not come back.
    await create('Night shift');
    http.expectOne({ method: 'POST', url: '/api/teams' }).flush(success(aTeam()));
    await settle(harness);
    await list([aTeam()]);
    expect(byId('invite-panel')).toBeNull();
  });
});
