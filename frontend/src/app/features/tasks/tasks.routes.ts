import { Routes } from '@angular/router';

const taskDialog = () => import('./task-dialog').then((m) => m.TaskDialog);

export const taskRoutes: Routes = [
  {
    path: '',
    loadComponent: () => import('./task-list').then((m) => m.TaskList),
    // Children, so the list stays on screen under the dialog.
    children: [
      { path: 'new', loadComponent: taskDialog },
      { path: ':id/edit', loadComponent: taskDialog },
    ],
  },
];
