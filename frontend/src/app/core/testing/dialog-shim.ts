/**
 * jsdom has `<dialog>` but not `showModal()` or `close()`. These only set `open`, which is enough to
 * see that a dialog was opened. Focus trapping, Escape and the backdrop are the browser's work, and
 * jsdom does not test them.
 */
export function shimDialog(): void {
  HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
    this.open = true;
  };
  HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
    this.open = false;
  };
}
