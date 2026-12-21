import { Component } from '@angular/core';

/** A placeholder so a login has somewhere to land. FE 4.0 (#46) replaces it with the real list. */
@Component({
  selector: 'app-task-list',
  template: `<h1 class="text-2xl font-semibold text-slate-900">Your tasks</h1>
    <p class="mt-1 text-sm text-slate-600">Nothing here yet. The list is coming.</p>`,
})
export class TaskList {}
