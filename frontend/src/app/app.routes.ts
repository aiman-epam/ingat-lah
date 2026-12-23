import { Routes } from '@angular/router';
import { authGuard } from './core/session/guards';

export const routes: Routes = [
  // First: the auth routes below match an empty path on their own, so a redirect after them is never reached.
  { path: '', pathMatch: 'full', redirectTo: 'tasks' },
  {
    path: '',
    loadChildren: () => import('./features/auth/auth.routes').then((m) => m.authRoutes),
  },
  {
    path: 'tasks',
    canActivate: [authGuard],
    loadChildren: () => import('./features/tasks/tasks.routes').then((m) => m.taskRoutes),
  },
  {
    path: 'history',
    title: 'History',
    canActivate: [authGuard],
    loadComponent: () => import('./features/tasks/task-history').then((m) => m.TaskHistory),
  },
  {
    path: 'teams',
    canActivate: [authGuard],
    children: [
      {
        path: '',
        title: 'Teams',
        loadComponent: () => import('./features/teams/team-list').then((m) => m.TeamList),
      },
      {
        path: ':id/board',
        title: 'Team board',
        loadComponent: () => import('./features/teams/team-board').then((m) => m.TeamBoard),
      },
    ],
  },
  {
    path: 'join',
    title: 'Join a team',
    canActivate: [authGuard],
    loadComponent: () => import('./features/teams/join-team').then((m) => m.JoinTeam),
  },
  {
    path: '**',
    title: 'Page not found',
    loadComponent: () => import('./core/layout/not-found').then((m) => m.NotFound),
  },
];
