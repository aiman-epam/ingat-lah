import { Routes } from '@angular/router';
import { authGuard } from './core/session/guards';

const taskDialog = () => import('./features/tasks/task-dialog').then((m) => m.TaskDialog);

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
        path: ':teamId',
        title: 'Team dashboard',
        loadComponent: () => import('./features/teams/team-dashboard').then((m) => m.TeamDashboard),
      },
      {
        path: ':teamId/board',
        title: 'Team board',
        loadComponent: () => import('./features/teams/team-board').then((m) => m.TeamBoard),
        // Children, so the board stays on screen under the dialog, as the list does.
        children: [
          { path: 'new', title: 'New task', loadComponent: taskDialog },
          { path: ':id/edit', title: 'Edit task', loadComponent: taskDialog },
        ],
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
