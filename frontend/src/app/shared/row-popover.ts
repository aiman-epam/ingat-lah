import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

/**
 * A small icon button on a row that opens a box under it: the details of the row, or a menu of its
 * actions. Click, Enter or Space opens and closes it. The details also open on hover. Escape or a
 * click outside closes it, and focus goes back to the button. The box stays in the page, hidden, so
 * a closed one is not reachable by keyboard or screen reader.
 */
@Component({
  selector: 'app-row-popover',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    class: 'relative inline-block',
    '(document:click)': 'outside($event)',
    '(keydown.escape)': 'escape()',
    '(mouseenter)': 'hover(true)',
    '(mouseleave)': 'hover(false)',
  },
  template: `
    <button
      #trigger
      type="button"
      class="btn-icon relative"
      [attr.aria-label]="label()"
      [attr.aria-haspopup]="kind() === 'menu' ? 'menu' : 'true'"
      [attr.aria-expanded]="open()"
      [attr.data-testid]="kind() === 'menu' ? 'actions' : 'details'"
      (click)="toggle()"
    >
      @if (kind() === 'menu') {
        <svg viewBox="0 0 20 20" class="h-4 w-4" fill="currentColor" aria-hidden="true">
          <path
            d="M13.6 2.6a2 2 0 0 1 2.8 2.8l-9 9-3.9 1 1-3.9 9.1-8.9Zm-1.4 3.2-6.4 6.3-.5 1.9 1.9-.5 6.3-6.4-1.3-1.3Z"
          />
        </svg>
      } @else {
        <svg viewBox="0 0 20 20" class="h-4 w-4" fill="currentColor" aria-hidden="true">
          <path
            d="M10 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16Zm0 1.5a6.5 6.5 0 1 1 0 13 6.5 6.5 0 0 1 0-13ZM9.2 9h1.6v5H9.2V9Zm0-3h1.6v1.6H9.2V6Z"
          />
        </svg>
      }
      @if (dot()) {
        <span
          class="absolute -right-0.5 -top-0.5 h-2 w-2 rounded-full bg-red-600"
          data-testid="overdue-dot"
          aria-hidden="true"
        ></span>
      }
    </button>
    <div
      [hidden]="!open()"
      [attr.role]="kind() === 'menu' ? 'menu' : null"
      class="absolute right-0 top-full z-20 pt-1"
      data-testid="popover"
      (click)="inside($event)"
    >
      <div
        class="flex min-w-44 flex-col gap-1 rounded border border-slate-200 bg-white p-2 text-sm shadow-lg"
      >
        <ng-content />
      </div>
    </div>
  `,
})
export class RowPopover {
  /** The accessible name of the button, such as `Actions: Fix login`. */
  readonly label = input.required<string>();
  /** `details` opens on hover too. A `menu` closes when an item is chosen. */
  readonly kind = input<'details' | 'menu'>('details');
  /** A small red dot on the button, for an overdue task. */
  readonly dot = input(false);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly trigger = viewChild.required<ElementRef<HTMLButtonElement>>('trigger');
  private readonly pinned = signal(false);
  private readonly hovered = signal(false);
  protected readonly open = computed(() => this.pinned() || this.hovered());

  /** A click pins or unpins it. Hover alone must not make the click close it: a tap fires `mouseenter` first. */
  protected toggle(): void {
    if (this.pinned()) {
      this.close();
    } else {
      this.pinned.set(true);
    }
  }

  protected hover(on: boolean): void {
    // A menu is for a click: hover would open it under a pointer passing by.
    if (this.kind() === 'details') {
      this.hovered.set(on);
    }
  }

  protected escape(): void {
    if (this.open()) {
      this.close();
      this.trigger().nativeElement.focus();
    }
  }

  protected outside(event: Event): void {
    if (!this.host.nativeElement.contains(event.target as Node)) {
      this.close();
    }
  }

  /** An item of a menu was chosen: close, and put focus where a dialog it opens can find it. */
  protected inside(event: Event): void {
    if (this.kind() === 'menu' && (event.target as HTMLElement).closest('button, a')) {
      this.close();
      this.trigger().nativeElement.focus();
    }
  }

  private close(): void {
    this.pinned.set(false);
    this.hovered.set(false);
  }
}
