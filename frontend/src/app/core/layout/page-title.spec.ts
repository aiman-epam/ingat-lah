import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TitleStrategy, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { PageTitle } from './page-title';

@Component({ template: '' })
class Blank {}

describe('PageTitle', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'one', title: 'Page one', component: Blank },
          { path: 'none', component: Blank },
        ]),
        { provide: TitleStrategy, useExisting: PageTitle },
      ],
    });
  });

  it('puts the page name before the app name', async () => {
    await RouterTestingHarness.create('/one');
    expect(document.title).toBe('Page one · Ingat-lah');
  });

  it('falls back to the app name when a page has no title', async () => {
    await RouterTestingHarness.create('/none');
    expect(document.title).toBe('Ingat-lah');
  });
});
