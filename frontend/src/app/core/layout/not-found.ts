import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found',
  imports: [RouterLink],
  template: `
    <section class="py-16 text-center">
      <h1 class="text-2xl font-semibold text-slate-900">Page not found</h1>
      <p class="mt-2 text-slate-600">
        Nothing lives at this address. It may have moved, or it never existed.
      </p>
      <a routerLink="/" class="mt-6 inline-block font-medium text-blue-700 underline">
        Back to the start
      </a>
    </section>
  `,
})
export class NotFound {}
