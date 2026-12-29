import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Team } from '../../core/api/api-types';
import { failure, success } from '../../core/testing/api-fixtures';
import { JoinTeam } from './join-team';

const TEAM: Team = {
  id: 'team-1',
  name: 'Project Kancil',
  description: null,
  role: 'MEMBER',
  createdAt: '2026-12-20T02:00:00Z',
};

async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

async function setup(url = '/join#a-code_123') {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'join', component: JoinTeam }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, JoinTeam);
  const el = harness.routeNativeElement as HTMLElement;
  // Focus only works on elements that are in the document.
  document.body.append(harness.fixture.nativeElement);

  const byId = (testId: string) => el.querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const click = async () => {
    byId('join')!.click();
    await settle(harness);
  };
  const request = () => http.expectOne({ method: 'POST', url: '/api/teams/join' });
  const answer = async (status: number, message: string) => {
    request().flush(failure(message), { status, statusText: 'Error' });
    await settle(harness);
  };

  return { harness, http, el, byId, click, request, answer };
}

describe('JoinTeam', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  it('joins nothing until the button is pressed', async () => {
    const { byId } = await setup();

    expect(byId('join')).not.toBeNull();
    // `verify()` in afterEach: opening the page made no request.
  });

  it('sends the code in the body and says which team was joined', async () => {
    const { harness, el, byId, click, request } = await setup();

    await click();
    const sent = request();
    expect(sent.request.body).toEqual({ token: 'a-code_123' });
    expect(sent.request.urlWithParams).toBe('/api/teams/join');
    sent.flush(success(TEAM));
    await settle(harness);

    expect(byId('joined')!.textContent).toContain('You joined Project Kancil.');
    expect(el.querySelector('a')!.getAttribute('href')).toBe('/teams');
    expect(byId('join')).toBeNull();
    expect(document.activeElement).toBe(el.querySelector('h1'));
  });

  it.each([
    [404, 'Invite not found'],
    [400, 'Validation failed'],
  ])('shows one plain message for a %i', async (status, message) => {
    const { el, byId, click, answer } = await setup();

    await click();
    await answer(status, message);

    expect(byId('bad-link')!.textContent).toContain('This invite link does not work');
    expect(el.textContent).not.toContain(message);
    expect(byId('join')).toBeNull();
    expect(document.activeElement).toBe(el.querySelector('h1'));
  });

  it('says the same without a code, and offers no button', async () => {
    const { byId } = await setup('/join');

    expect(byId('bad-link')).not.toBeNull();
    expect(byId('join')).toBeNull();
  });

  it('leaves a lost connection to the banner and can try again', async () => {
    const { harness, byId, click, request } = await setup();

    await click();
    request().error(new ProgressEvent('error'));
    await settle(harness);

    expect(byId('error')).toBeNull();
    expect(byId('bad-link')).toBeNull();
    await click();
    request().flush(success(TEAM));
    await settle(harness);
    expect(byId('joined')!.textContent).toContain('Project Kancil');
  });

  it('shows no message when the session ended, as the app is on its way to the login page', async () => {
    const { byId, click, answer } = await setup();

    await click();
    await answer(401, 'Authentication required');

    expect(byId('error')).toBeNull();
    expect(byId('bad-link')).toBeNull();
    expect(byId('join')).not.toBeNull();
  });

  it('shows the message of another refusal', async () => {
    const { byId, click, answer } = await setup();

    await click();
    await answer(403, 'Invalid or missing CSRF token');

    expect(byId('error')!.textContent).toContain('Invalid or missing CSRF token');
    expect(byId('join')).not.toBeNull();
  });

  it('asks once while a join is running', async () => {
    const { harness, byId, click, request } = await setup();

    await click();
    await click();

    // Not `disabled`, which would drop keyboard focus.
    expect((byId('join') as HTMLButtonElement).disabled).toBe(false);
    expect(byId('join')!.getAttribute('aria-disabled')).toBe('true');
    // `expectOne` fails when there are two.
    request().flush(success(TEAM));
    await settle(harness);
  });

  it('starts over for a second invite opened in the same tab', async () => {
    const { harness, byId, click, request, answer } = await setup();
    await click();
    await answer(404, 'Invite not found');

    await harness.navigateByUrl('/join#another-code');
    await settle(harness);

    expect(byId('bad-link')).toBeNull();
    await click();
    const sent = request();
    expect(sent.request.body).toEqual({ token: 'another-code' });
    sent.flush(success(TEAM));
    await settle(harness);
  });

  it('ignores the answer for a code that was replaced', async () => {
    const { harness, byId, click, request } = await setup();
    await click();
    const first = request();

    await harness.navigateByUrl('/join#another-code');
    await settle(harness);
    first.flush(failure('Invite not found'), { status: 404, statusText: 'Not Found' });
    await settle(harness);

    expect(byId('bad-link')).toBeNull();
    expect(byId('join')).not.toBeNull();
  });

  it('does not report a join for a code that was replaced', async () => {
    const { harness, byId, click, request } = await setup();
    await click();
    const first = request();

    await harness.navigateByUrl('/join#another-code');
    await settle(harness);
    first.flush(success(TEAM));
    await settle(harness);

    expect(byId('joined')!.textContent!.trim()).toBe('');
    expect(byId('join')).not.toBeNull();
  });
});
