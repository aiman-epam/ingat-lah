import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { failure, success } from '../../core/testing/api-fixtures';
import { VerifyEmail } from './verify-email';

async function settle(harness: RouterTestingHarness) {
  await new Promise((resolve) => setTimeout(resolve));
  harness.detectChanges();
}

async function setup(url = '/verify#a-token_123') {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'verify', component: VerifyEmail }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url, VerifyEmail);
  const el = harness.routeNativeElement as HTMLElement;
  // Focus only works on elements that are in the document.
  document.body.append(harness.fixture.nativeElement);

  const byId = (testId: string) => el.querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const click = async () => {
    byId('confirm')!.click();
    await settle(harness);
  };
  const request = () => http.expectOne({ method: 'POST', url: '/api/auth/verify' });
  return { harness, http, el, byId, click, request };
}

describe('VerifyEmail', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.body.innerHTML = '';
  });

  it('verifies nothing until the button is pressed', async () => {
    const { byId } = await setup();

    expect(byId('confirm')).not.toBeNull();
    // `verify()` in afterEach: opening the page made no request.
  });

  it('sends the token in the body, and says the email is confirmed', async () => {
    const { harness, el, byId, click, request } = await setup();

    await click();
    const sent = request();
    expect(sent.request.body).toEqual({ token: 'a-token_123' });
    expect(sent.request.urlWithParams).toBe('/api/auth/verify');
    sent.flush(success());
    await settle(harness);

    expect(byId('verified')!.textContent).toContain('Your email is confirmed');
    expect(el.querySelector('a')!.getAttribute('href')).toBe('/login');
    expect(byId('confirm')).toBeNull();
    expect(document.activeElement).toBe(el.querySelector('h1'));
  });

  it('says the link does not work on a 404', async () => {
    const { harness, byId, click, request } = await setup();

    await click();
    request().flush(failure('This link is not valid'), { status: 404, statusText: 'Not Found' });
    await settle(harness);

    expect(byId('bad-link')).not.toBeNull();
    expect(byId('confirm')).toBeNull();
    expect(byId('verified')!.textContent!.trim()).toBe('');
  });

  it('says the link does not work when there is no token', async () => {
    const { byId } = await setup('/verify');

    expect(byId('bad-link')).not.toBeNull();
    expect(byId('confirm')).toBeNull();
  });

  it('sends one request for two quick presses', async () => {
    const { harness, byId, request } = await setup();

    byId('confirm')!.click();
    byId('confirm')!.click();
    await settle(harness);

    request().flush(success());
  });

  it('shows a refusal that is not a bad link, and lets the person press again', async () => {
    const { harness, byId, click, request } = await setup();

    await click();
    request().flush(failure('Too many attempts, try again later'), {
      status: 429,
      statusText: 'Too Many Requests',
    });
    await settle(harness);

    expect(byId('error')!.textContent).toContain('Too many attempts');
    expect(byId('confirm')).not.toBeNull();
  });
});
