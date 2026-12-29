import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Page, TaskStatus, Team, TeamMember } from '../../core/api/api-types';
import { aPage, aTask, failure, success } from '../../core/testing/api-fixtures';
import { alerts } from '../../core/testing/form-helpers';
import { shimDialog } from '../../core/testing/dialog-shim';
import { TeamDashboard } from './team-dashboard';

const TEAM: Team = {
  id: 'team-1',
  name: 'Project Kancil',
  description: 'The team that ships the kancil app',
  role: 'MEMBER',
  createdAt: '2026-12-20T02:00:00Z',
};
const STATUS_ORDER: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'];

function aMember(id: string, name: string, role: 'LEADER' | 'MEMBER' = 'MEMBER'): TeamMember {
  return { user: { id, fullName: name }, role, joinedAt: '2026-12-20T02:00:00Z' };
}

function membersPage(content: TeamMember[], total = content.length): Page<TeamMember> {
  return { content, page: 0, size: 100, totalElements: total, totalPages: 1 };
}

/** Lets a navigation and the resources finish, then renders. `whenStable()` would hang on an open request. */
async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

async function setup(url = '/teams/team-1') {
  shimDialog();
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          { path: 'teams/:teamId', component: TeamDashboard },
          { path: 'teams/:teamId/board', component: TeamDashboard },
        ],
        withComponentInputBinding(),
      ),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, TeamDashboard);
  const el = harness.routeNativeElement as HTMLElement;
  const byId = (id: string) => el.querySelector<HTMLElement>(`[data-testid="${id}"]`);
  const all = (id: string) => Array.from(el.querySelectorAll<HTMLElement>(`[data-testid="${id}"]`));

  const team = () => http.expectOne('/api/teams/team-1');
  const members = () => http.expectOne((r) => r.url === '/api/teams/team-1/members');
  const countOf = (status: TaskStatus) =>
    http.expectOne(
      (r) =>
        r.url === '/api/tasks' &&
        r.params.get('teamId') === 'team-1' &&
        r.params.get('status') === status &&
        r.params.get('size') === '1',
    );
  /** Answers the team, then every count and the members. */
  const answerAll = async (
    counts: Partial<Record<TaskStatus, number>> = {},
    list: TeamMember[] = [],
  ) => {
    team().flush(success(TEAM));
    await settle(harness);
    for (const status of STATUS_ORDER) {
      countOf(status).flush(success(aPage([aTask()], { totalElements: counts[status] ?? 0 })));
    }
    members().flush(success(membersPage(list)));
    await settle(harness);
  };
  return { harness, http, el, byId, all, team, members, countOf, answerAll };
}

const LEADER_TEAM: Team = { ...TEAM, role: 'LEADER' };

describe('TeamDashboard', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  it('shows the name, the description and your role', async () => {
    const { byId, answerAll } = await setup();
    await answerAll();

    expect(byId('team-name')!.textContent).toContain('Project Kancil');
    expect(byId('description')!.textContent).toContain('The team that ships the kancil app');
    expect(byId('role')!.textContent).toContain('a member');
    expect(byId('no-description')).toBeNull();
  });

  it('says there is no description yet when there is none', async () => {
    const { harness, byId, team, countOf, members } = await setup();
    team().flush(success({ ...TEAM, description: null }));
    await settle(harness);
    STATUS_ORDER.forEach((s) => countOf(s).flush(success(aPage([]))));
    members().flush(success(membersPage([])));
    await settle(harness);

    expect(byId('no-description')!.textContent).toContain('No description yet');
    expect(byId('description')).toBeNull();
  });

  it('asks for each status with size 1, and draws the donut from the totals', async () => {
    const { byId, answerAll } = await setup();
    await answerAll({ TODO: 3, IN_PROGRESS: 1, IN_REVIEW: 0, DONE: 4 });

    expect(byId('total')!.textContent).toContain('8');
    expect(byId('legend-TODO')!.textContent).toContain('3');
    expect(byId('legend-IN_PROGRESS')!.textContent).toContain('1');
    expect(byId('legend-IN_REVIEW')!.textContent).toContain('0');
    expect(byId('legend-DONE')!.textContent).toContain('4');
    // 3 of 8 is 37.5, and a status with none has no arc, so colour is not the only thing to read.
    expect(byId('arc-TODO')!.getAttribute('stroke-dasharray')).toBe('37.5 62.5');
    expect(byId('arc-IN_REVIEW')).toBeNull();
  });

  it('draws no donut while one count is still loading', async () => {
    const { harness, byId, team, countOf, members } = await setup();
    team().flush(success(TEAM));
    await settle(harness);
    for (const status of STATUS_ORDER.slice(0, 3)) {
      countOf(status).flush(success(aPage([], { totalElements: 5 })));
    }
    members().flush(success(membersPage([])));
    await settle(harness);

    expect(byId('counts-loading')).not.toBeNull();
    expect(byId('total')).toBeNull();

    countOf('DONE').flush(success(aPage([], { totalElements: 1 })));
    await settle(harness);
    expect(byId('total')!.textContent).toContain('16');
  });

  it('draws an empty ring for a team with no tasks', async () => {
    const { el, byId, answerAll } = await setup();
    await answerAll();

    expect(byId('total')!.textContent).toContain('0');
    expect(el.querySelectorAll('[data-testid^="arc-"]')).toHaveLength(0);
  });

  it('lists the members with their roles', async () => {
    const { all, byId, answerAll } = await setup();
    await answerAll({}, [aMember('u1', 'Aiman', 'LEADER'), aMember('u2', 'Siti')]);

    expect(all('member-name').map((n) => n.textContent!.trim())).toEqual(['Aiman', 'Siti']);
    expect(all('member-role').map((n) => n.textContent!.trim())).toEqual(['Leader', 'Member']);
    expect(byId('members-more')).toBeNull();
  });

  it('says so when there are more members than it loaded', async () => {
    const { harness, byId, team, countOf, members } = await setup();
    team().flush(success(TEAM));
    await settle(harness);
    STATUS_ORDER.forEach((s) => countOf(s).flush(success(aPage([]))));
    members().flush(success(membersPage([aMember('u1', 'Aiman')], 130)));
    await settle(harness);

    expect(byId('members-more')!.textContent).toContain('first 1 of 130');
  });

  it('asks for the members with the API limit of 100', async () => {
    const { harness, team, countOf, members } = await setup();
    team().flush(success(TEAM));
    await settle(harness);
    STATUS_ORDER.forEach((s) => countOf(s).flush(success(aPage([]))));
    const request = members();
    expect(request.request.params.get('size')).toBe('100');
    request.flush(success(membersPage([])));
    await settle(harness);
  });

  it('shows a failed count in its own card, and the rest of the page stays', async () => {
    const { harness, el, byId, team, countOf, members } = await setup();
    team().flush(success(TEAM));
    await settle(harness);
    countOf('TODO').flush(failure('Boom'), { status: 500, statusText: 'Server Error' });
    for (const status of STATUS_ORDER.slice(1)) {
      countOf(status).flush(success(aPage([])));
    }
    members().flush(success(membersPage([aMember('u1', 'Aiman')])));
    await settle(harness);

    expect(byId('status-card')!.querySelector('[data-testid="retry"]')).not.toBeNull();
    expect(byId('status-card')!.querySelector('[data-testid="total"]')).toBeNull();
    expect(byId('members-card')!.textContent).toContain('Aiman');
    expect(el.querySelector('[data-testid="team-name"]')).not.toBeNull();

    byId('status-card')!.querySelector<HTMLButtonElement>('[data-testid="retry"]')!.click();
    await settle(harness);
    countOf('TODO').flush(success(aPage([], { totalElements: 2 })));
    await settle(harness);
    expect(byId('total')!.textContent).toContain('2');
  });

  it('shows a failed member list in its own card', async () => {
    const { harness, byId, team, countOf, members } = await setup();
    team().flush(success(TEAM));
    await settle(harness);
    STATUS_ORDER.forEach((s) => countOf(s).flush(success(aPage([]))));
    members().flush(failure('Boom'), { status: 500, statusText: 'Server Error' });
    await settle(harness);

    expect(byId('members-card')!.querySelector('[data-testid="retry"]')).not.toBeNull();
    expect(byId('status-card')!.querySelector('[data-testid="total"]')).not.toBeNull();
  });

  it('says the team is gone for a team that is not yours, and asks for nothing else', async () => {
    const { harness, byId, team, countOf, members } = await setup();
    team().flush(failure('Team not found'), { status: 404, statusText: 'Not Found' });
    await settle(harness);

    expect(byId('gone')).not.toBeNull();
    expect(byId('status-card')).toBeNull();
    // The counts and the members are asked for with the team, and the page does not show their answers.
    STATUS_ORDER.forEach((s) =>
      countOf(s).flush(failure('Team not found'), { status: 404, statusText: 'Not Found' }),
    );
    members().flush(failure('Team not found'), { status: 404, statusText: 'Not Found' });
    await settle(harness);
    expect(byId('gone')).not.toBeNull();
  });

  it('marks the dashboard as the open view in the switch, and links the board', async () => {
    const { byId, answerAll } = await setup();
    await answerAll();

    expect(byId('nav-dashboard')!.getAttribute('aria-current')).toBe('page');
    expect(byId('nav-board')!.getAttribute('aria-current')).toBeNull();
    expect(byId('nav-board')!.getAttribute('href')).toBe('/teams/team-1/board');
    expect(byId('nav-dashboard')!.getAttribute('href')).toBe('/teams/team-1');
  });

  describe('the description dialog', () => {
    async function asLeader(team: Team = LEADER_TEAM) {
      const context = await setup();
      context.team().flush(success(team));
      await settle(context.harness);
      STATUS_ORDER.forEach((s) => context.countOf(s).flush(success(aPage([]))));
      context.members().flush(success(membersPage([])));
      await settle(context.harness);
      return context;
    }
    const open = async (context: Awaited<ReturnType<typeof asLeader>>) => {
      context.byId('edit-description')!.click();
      await settle(context.harness);
    };
    const save = async (context: Awaited<ReturnType<typeof asLeader>>, text?: string) => {
      const area = context.el.querySelector<HTMLTextAreaElement>('#team-description')!;
      if (text !== undefined) {
        area.value = text;
        area.dispatchEvent(new Event('input'));
      }
      context.byId('save')!.click();
      await settle(context.harness);
    };

    it('has an Edit button for the leader only', async () => {
      const leader = await asLeader();
      expect(leader.byId('edit-description')).not.toBeNull();

      document.body.innerHTML = '';
      TestBed.resetTestingModule();
      const member = await asLeader(TEAM);
      expect(member.byId('edit-description')).toBeNull();
    });

    it('starts with the current description, saves the trimmed text, and reloads the team', async () => {
      const context = await asLeader();
      await open(context);
      expect(context.el.querySelector<HTMLTextAreaElement>('#team-description')!.value).toBe(
        TEAM.description,
      );

      await save(context, '  A new text  ');
      const patch = context.http.expectOne('/api/teams/team-1');
      expect(patch.request.method).toBe('PATCH');
      expect(patch.request.body).toEqual({ description: 'A new text' });
      patch.flush(success({ ...LEADER_TEAM, description: 'A new text' }));
      await settle(context.harness);

      context.team().flush(success({ ...LEADER_TEAM, description: 'A new text' }));
      await settle(context.harness);
      expect(context.el.querySelector('dialog')).toBeNull();
      expect(context.byId('description')!.textContent).toContain('A new text');
      expect(context.byId('notice')!.textContent).toContain('Description saved.');
    });

    it('clears the old success message when the dialog is opened again', async () => {
      const context = await asLeader();
      await open(context);
      await save(context, 'One');
      context.http
        .expectOne('/api/teams/team-1')
        .flush(success({ ...LEADER_TEAM, description: 'One' }));
      await settle(context.harness);
      context.team().flush(success({ ...LEADER_TEAM, description: 'One' }));
      await settle(context.harness);
      expect(context.byId('notice')!.textContent).toContain('Description saved.');

      await open(context);

      expect(context.byId('notice')!.textContent!.trim()).toBe('');
    });

    it('clears the description when it is saved empty', async () => {
      const context = await asLeader();
      await open(context);

      await save(context, '   ');
      const patch = context.http.expectOne('/api/teams/team-1');
      expect(patch.request.body).toEqual({ description: '' });
      patch.flush(success({ ...LEADER_TEAM, description: null }));
      await settle(context.harness);
      context.team().flush(success({ ...LEADER_TEAM, description: null }));
      await settle(context.harness);

      expect(context.byId('no-description')).not.toBeNull();
    });

    it('stops a description over 500 characters before the request', async () => {
      const context = await asLeader();
      await open(context);

      await save(context, 'x'.repeat(501));

      expect(alerts(context.el)).toContain('Keep the description to 500 characters.');
      expect(context.el.querySelector('dialog')).not.toBeNull();
      // `verify()` in afterEach: no request was made.
    });

    it('keeps the dialog open and says why when the save is refused', async () => {
      const context = await asLeader();
      await open(context);

      await save(context, 'Mine now');
      context.http
        .expectOne('/api/teams/team-1')
        .flush(failure('Only the team leader can do this'), {
          status: 403,
          statusText: 'Forbidden',
        });
      await settle(context.harness);

      expect(context.el.querySelector('dialog')).not.toBeNull();
      expect(context.byId('error')!.textContent).toContain('Only the team leader');
      expect(context.el.querySelector<HTMLTextAreaElement>('#team-description')!.value).toBe(
        'Mine now',
      );
    });

    it('closes without a request on Cancel', async () => {
      const context = await asLeader();
      await open(context);

      context.byId('cancel')!.click();
      await settle(context.harness);

      expect(context.el.querySelector('dialog')).toBeNull();
    });
  });
});
