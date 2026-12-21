import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { aUser, failure, success } from '../testing/api-fixtures';
import { Session } from './session';

describe('Session', () => {
  let session: Session;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    session = TestBed.inject(Session);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('starts with an unknown status and no user', () => {
    expect(session.status()).toBe('unknown');
    expect(session.user()).toBeNull();
  });

  it('is authenticated with the user that /api/users/me returns', async () => {
    const loaded = firstValueFrom(session.load());

    http.expectOne('/api/users/me').flush(success(aUser));
    await loaded;

    expect(session.status()).toBe('authenticated');
    expect(session.user()).toEqual(aUser);
  });

  it('is anonymous when /api/users/me says 401', async () => {
    const loaded = firstValueFrom(session.load());

    http
      .expectOne('/api/users/me')
      .flush(failure('Authentication required'), { status: 401, statusText: 'Unauthorized' });
    await loaded;

    expect(session.status()).toBe('anonymous');
    expect(session.user()).toBeNull();
  });

  it('stays unknown when the server cannot be reached', async () => {
    const loaded = firstValueFrom(session.load());

    http.expectOne('/api/users/me').error(new ProgressEvent('error'));
    await loaded;

    expect(session.status()).toBe('unknown');
  });

  it('forgets the user when it is cleared', () => {
    session.signIn(aUser);

    session.clear();

    expect(session.status()).toBe('anonymous');
    expect(session.user()).toBeNull();
  });

  it('is checking only while the first check runs', async () => {
    expect(session.checking()).toBe(false);

    const loaded = firstValueFrom(session.load());
    expect(session.checking()).toBe(true);

    http.expectOne('/api/users/me').flush(success(aUser));
    await loaded;
    expect(session.checking()).toBe(false);
  });

  it('does not undo a sign-in when the first check ends with a late 401', async () => {
    const loaded = firstValueFrom(session.load());
    session.signIn(aUser);

    http
      .expectOne('/api/users/me')
      .flush(failure('Authentication required'), { status: 401, statusText: 'Unauthorized' });
    await loaded;

    expect(session.status()).toBe('authenticated');
    expect(session.user()).toEqual(aUser);
  });
});
