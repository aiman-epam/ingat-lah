import { Routes } from '@angular/router';
import { guestGuard } from '../../core/session/guards';

export const authRoutes: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    loadComponent: () => import('./login').then((m) => m.Login),
  },
  {
    path: 'register',
    canActivate: [guestGuard],
    loadComponent: () => import('./register').then((m) => m.Register),
  },
];
