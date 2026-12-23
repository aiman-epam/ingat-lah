import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { Connection } from './core/api/connection';

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  it('shows the app name in the header and no banner at the start', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('header')?.textContent).toContain('Ingat-lah');
    expect(compiled.querySelector('[role="alert"]')).toBeNull();
  });

  it('shows the banner when the connection is lost, and hides it when dismissed', async () => {
    const fixture = TestBed.createComponent(App);
    const connection = TestBed.inject(Connection);
    const compiled = fixture.nativeElement as HTMLElement;

    connection.failed(0);
    await fixture.whenStable();
    expect(compiled.querySelector('[role="alert"]')?.textContent).toContain(
      "Can't reach the server",
    );

    compiled.querySelector<HTMLButtonElement>('[role="alert"] button')?.click();
    await fixture.whenStable();
    expect(compiled.querySelector('[role="alert"]')).toBeNull();
  });
});

describe('App skip link', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('moves focus to the main content without leaving the page', async () => {
    const fixture = TestBed.createComponent(App);
    document.body.appendChild(fixture.nativeElement);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;

    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    root.querySelector('[data-testid="skip"]')!.dispatchEvent(click);

    expect(click.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(root.querySelector('main'));
    fixture.nativeElement.remove();
  });
});
