import { Routes } from '@angular/router';
import { authGuard } from './core/session/guards';

export const routes: Routes = [
  {
    path: '',
    loadChildren: () => import('./features/auth/auth.routes').then((m) => m.authRoutes),
  },
  { path: '', pathMatch: 'full', redirectTo: 'tasks' },
  {
    path: 'tasks',
    canActivate: [authGuard],
    loadChildren: () => import('./features/tasks/tasks.routes').then((m) => m.taskRoutes),
  },
  {
    path: '**',
    loadComponent: () => import('./core/layout/not-found').then((m) => m.NotFound),
  },
];
