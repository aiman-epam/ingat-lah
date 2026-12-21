/** Types into an input the way a person does, so a signal form sees it. */
export function type(root: HTMLElement, selector: string, value: string): void {
  const input = root.querySelector<HTMLInputElement>(selector);
  if (!input) {
    throw new Error(`No input for ${selector}`);
  }
  input.value = value;
  input.dispatchEvent(new Event('input', { bubbles: true }));
}

export function submitForm(root: HTMLElement): void {
  root.querySelector('form')?.dispatchEvent(new Event('submit', { cancelable: true }));
}

/** The text of the alerts under one input or on the form. */
export function alerts(root: HTMLElement): string[] {
  return Array.from(root.querySelectorAll('[role="alert"]')).map((el) => el.textContent.trim());
}
