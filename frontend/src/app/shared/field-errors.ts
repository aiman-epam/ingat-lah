import { Component, input } from '@angular/core';
import { FieldTree } from '@angular/forms/signals';

/** The messages of one field, shown once the person has touched it or submitted. */
@Component({
  selector: 'app-field-errors',
  template: `
    @if (field()().touched()) {
      @for (error of field()().errors(); track $index) {
        <p class="mt-1 text-sm text-red-700" role="alert">{{ error.message }}</p>
      }
    }
  `,
})
export class FieldErrors {
  readonly field = input.required<FieldTree<string>>();
}
