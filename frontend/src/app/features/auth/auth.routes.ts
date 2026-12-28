import { Routes } from '@angular/router';
import { guestGuard } from '../../core/session/guards';

export const authRoutes: Routes = [
  {
    path: 'login',
    title: 'Log in',
    canActivate: [guestGuard],
    loadComponent: () => import('./login').then((m) => m.Login),
  },
  {
    path: 'register',
    title: 'Create an account',
    canActivate: [guestGuard],
    loadComponent: () => import('./register').then((m) => m.Register),
  },
  {
    // Not behind a guard: the link may be opened logged in or out, and it only uses a token.
    path: 'verify',
    title: 'Confirm your email',
    loadComponent: () => import('./verify-email').then((m) => m.VerifyEmail),
  },
];
