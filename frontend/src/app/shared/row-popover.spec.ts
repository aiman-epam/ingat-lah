import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { RowPopover } from './row-popover';

@Component({
  imports: [RowPopover],
  template: `
    <app-row-popover label="Details: A" [dot]="dot">
      <p data-testid="details-text">Some details</p>
    </app-row-popover>
    <app-row-popover label="Actions: A" kind="menu">
      <button type="button" data-testid="item">Do it</button>
    </app-row-popover>
    <p data-testid="outside">Elsewhere</p>
  `,
})
class Host {
  dot = false;
}

function setup(dot = false) {
  const fixture = TestBed.createComponent(Host);
  fixture.componentInstance.dot = dot;
  document.body.append(fixture.nativeElement);
  fixture.detectChanges();
  const el = fixture.nativeElement as HTMLElement;
  const details = el.querySelector<HTMLButtonElement>('[data-testid="details"]')!;
  const actions = el.querySelector<HTMLButtonElement>('[data-testid="actions"]')!;
  const boxes = () => Array.from(el.querySelectorAll<HTMLElement>('[data-testid="popover"]'));
  const isOpen = (i: number) => !boxes()[i].hasAttribute('hidden');
  const flush = () => fixture.detectChanges();
  return { el, details, actions, isOpen, flush };
}

describe('RowPopover', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('is closed at first and says so to assistive tech', () => {
    const { details, isOpen } = setup();

    expect(isOpen(0)).toBe(false);
    expect(details.getAttribute('aria-expanded')).toBe('false');
    expect(details.getAttribute('aria-label')).toBe('Details: A');
  });

  it('opens and closes on click', () => {
    const { details, isOpen, flush } = setup();

    details.click();
    flush();
    expect(isOpen(0)).toBe(true);
    expect(details.getAttribute('aria-expanded')).toBe('true');

    details.click();
    flush();
    expect(isOpen(0)).toBe(false);
  });

  it('opens the details on hover and closes them on leave, but not a menu', () => {
    const { el, isOpen, flush } = setup();
    const [detailsHost, menuHost] = Array.from(el.querySelectorAll('app-row-popover'));

    detailsHost.dispatchEvent(new Event('mouseenter'));
    menuHost.dispatchEvent(new Event('mouseenter'));
    flush();
    expect(isOpen(0)).toBe(true);
    expect(isOpen(1)).toBe(false);

    detailsHost.dispatchEvent(new Event('mouseleave'));
    flush();
    expect(isOpen(0)).toBe(false);
  });

  it('keeps the details open when a click follows the hover, as a tap does', () => {
    const { el, details, isOpen, flush } = setup();
    const host = el.querySelector('app-row-popover')!;

    host.dispatchEvent(new Event('mouseenter'));
    details.click();
    flush();
    expect(isOpen(0)).toBe(true);

    host.dispatchEvent(new Event('mouseleave'));
    flush();
    expect(isOpen(0), 'pinned by the click, so leaving does not close it').toBe(true);

    details.click();
    flush();
    expect(isOpen(0)).toBe(false);
  });

  it('closes on Escape and gives focus back to its button', () => {
    const { el, actions, isOpen, flush } = setup();
    actions.click();
    flush();
    expect(isOpen(1)).toBe(true);

    el.querySelector<HTMLElement>('[data-testid="item"]')!.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    flush();

    expect(isOpen(1)).toBe(false);
    expect(document.activeElement).toBe(actions);
  });

  it('closes on a click outside, and not on a click inside the details', () => {
    const { el, details, isOpen, flush } = setup();
    details.click();
    flush();

    el.querySelector<HTMLElement>('[data-testid="details-text"]')!.click();
    flush();
    expect(isOpen(0)).toBe(true);

    el.querySelector<HTMLElement>('[data-testid="outside"]')!.click();
    flush();
    expect(isOpen(0)).toBe(false);
  });

  it('closes a menu when an item is chosen, and moves focus to its button', () => {
    const { el, actions, isOpen, flush } = setup();
    actions.click();
    flush();

    el.querySelector<HTMLElement>('[data-testid="item"]')!.click();
    flush();

    expect(isOpen(1)).toBe(false);
    expect(document.activeElement).toBe(actions);
  });

  it('shows the red dot only when asked', () => {
    expect(setup(true).el.querySelector('[data-testid="overdue-dot"]')).not.toBeNull();
    document.body.innerHTML = '';
    expect(setup(false).el.querySelector('[data-testid="overdue-dot"]')).toBeNull();
  });
});
