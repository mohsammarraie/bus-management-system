import { Routes } from '@angular/router';
import { requireAccount } from './core/auth/account.guard';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'overview' },
  {
    path: 'buses',
    title: 'nav.buses',
    canActivate: [requireAccount('ADMIN')],
    loadChildren: () => import('./features/buses/buses.routes').then((m) => m.BUSES_ROUTES),
  },
  {
    path: 'overview',
    title: 'nav.overview',
    loadComponent: () => import('./features/overview/overview').then((m) => m.Overview),
  },
  {
    path: 'preferences',
    title: 'preferences.title',
    loadComponent: () => import('./features/preferences/preferences').then((m) => m.Preferences),
  },
  {
    path: 'account',
    title: 'auth.pages.account.title',
    data: { area: 'account' },
    canActivate: [requireAccount()],
    loadComponent: () => import('./features/account/account').then((m) => m.AccountPage),
  },
  {
    path: 'administration',
    title: 'auth.pages.admin.title',
    data: { area: 'admin' },
    canActivate: [requireAccount('ADMIN')],
    loadComponent: () => import('./features/account/account').then((m) => m.AccountPage),
  },
  {
    path: 'reports',
    title: 'nav.tripHistory',
    canActivate: [requireAccount('ADMIN')],
    loadComponent: () => import('./features/reporting/reporting-page').then((m) => m.ReportingPage),
  },
  {
    path: 'trips',
    title: 'nav.trips',
    canActivate: [requireAccount('PASSENGER')],
    loadComponent: () =>
      import('./features/tracking/passenger-tracking').then((m) => m.PassengerTracking),
  },
  {
    path: 'driver',
    title: 'auth.pages.driver.title',
    canActivateChild: [requireAccount('DRIVER')],
    loadChildren: () => import('./features/trips/driver.routes').then((m) => m.DRIVER_ROUTES),
  },
  ...(['routes', 'stops'] as const).map((resource) => ({
    path: resource,
    title: 'nav.' + resource,
    data: { resource },
    canActivate: [requireAccount('ADMIN')],
    loadComponent: () =>
      import('./features/routing/routing-page').then((m) => m.RoutingPageComponent),
  })),
  ...(
    [
      ['schedules', 'nav.schedules'],
      ['schedule-assignments', 'nav.scheduleAssignments'],
    ] as const
  ).map(([resource, title]) => ({
    path: resource,
    title,
    data: { resource },
    canActivate: [requireAccount('ADMIN')],
    loadComponent: () =>
      import('./features/scheduling/scheduling-page').then((m) => m.SchedulingPage),
  })),
  {
    path: '**',
    title: 'notFound.eyebrow',
    loadComponent: () => import('./features/not-found/not-found').then((m) => m.NotFound),
  },
];
