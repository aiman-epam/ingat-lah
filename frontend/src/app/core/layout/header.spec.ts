import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Session } from '../session/session';
import { aUser, success } from '../testing/api-fixtures';
import { Header } from './header';

describe('Header', () => {
  it('shows the name and logs out', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    TestBed.inject(Session).signIn(aUser);
    const fixture = TestBed.createComponent(Header);
    const el = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
    expect(el.textContent).toContain('Aiman Razak');
    const links = Array.from(el.querySelectorAll('nav a'), (a) => a.getAttribute('href'));
    expect(links).toEqual(['/tasks', '/history', '/teams']);

    el.querySelector<HTMLButtonElement>('button')?.click();
    TestBed.inject(HttpTestingController).expectOne('/api/auth/logout').flush(success());
    await fixture.whenStable();

    expect(TestBed.inject(Session).user()).toBeNull();
    expect(el.textContent).not.toContain('Aiman Razak');
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('has no log out button for an anonymous visitor', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(Header);
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('button')).toBeNull();
    expect(fixture.nativeElement.querySelector('nav')).toBeNull();
  });
});
