import { Routes } from '@angular/router';

export const DRIVER_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./driver-page').then((module) => module.DriverPage),
  },
  {
    path: 'bookings/:id',
    title: 'trips.booking',
    data: { kind: 'booking' },
    loadComponent: () => import('./trip-detail').then((module) => module.TripDetail),
  },
  {
    path: 'trips/:id',
    title: 'trips.trip',
    data: { kind: 'trip' },
    loadComponent: () => import('./trip-detail').then((module) => module.TripDetail),
  },
];
