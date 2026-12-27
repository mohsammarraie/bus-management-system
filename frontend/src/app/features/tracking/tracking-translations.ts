import { provideTranslocoScope } from '@jsverse/transloco';

export const TRACKING_TRANSLATIONS = provideTranslocoScope({
  scope: 'tracking',
  loader: {
    en: () => import('./messages/en.json').then((module) => module.default),
    de: () => import('./messages/de.json').then((module) => module.default),
    ar: () => import('./messages/ar.json').then((module) => module.default),
  },
});
