import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    loadChildren: () => import('./features/auth/auth.routes').then((m) => m.authRoutes),
  },
  {
    path: 'tasks',
    loadChildren: () => import('./features/tasks/tasks.routes').then((m) => m.taskRoutes),
  },
  {
    path: '**',
    loadComponent: () => import('./core/layout/not-found').then((m) => m.NotFound),
  },
];
