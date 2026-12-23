import {
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

/**
 * A native modal `<dialog>`: the browser traps focus and makes the page under it inert. It is open
 * for as long as it exists. Escape only asks (`dismiss`), and the parent removes it. Focus then goes
 * back to where it was.
 */
@Component({
  selector: 'app-modal',
  template: `
    <dialog
      #dialog
      class="m-auto w-[min(32rem,calc(100%-2rem))] rounded-lg border border-slate-200 bg-white p-6 text-slate-900 shadow-xl backdrop:bg-slate-900/50"
      [attr.aria-labelledby]="labelledBy()"
      (cancel)="$event.preventDefault(); dismiss.emit()"
      (close)="dismiss.emit()"
    >
      <ng-content />
    </dialog>
  `,
})
export class Modal {
  /** The id of the heading inside. */
  readonly labelledBy = input.required<string>();
  readonly dismiss = output<void>();

  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  constructor() {
    const opener = document.activeElement;
    let element: HTMLDialogElement | undefined;
    afterNextRender(() => {
      element = this.dialog().nativeElement;
      element.showModal();
    });
    inject(DestroyRef).onDestroy(() => {
      element?.close();
      if (opener instanceof HTMLElement && opener.isConnected) {
        opener.focus();
      }
    });
  }
}
