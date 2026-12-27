import AxeBuilder from '@axe-core/playwright';
import { expect, Page } from '@playwright/test';
import { test } from './fixtures';
import type { Position, TripLocation } from '../src/app/features/tracking/tracking.api';

const latestUrl = '**/api/v1/passenger/trips/21/locations/latest';
const uploadUrl = '**/api/v1/driver/trips/21/locations';
const time = '2027-01-15T08:30:00Z';
const position: Position = {
  latitude: 52.52,
  longitude: 13.405,
  accuracyMeters: 12,
  capturedAt: time,
  receivedAt: time,
};
const emptyPage = { content: [], page: 0, size: 20, totalPages: 0, totalElements: 0 };

async function session(page: Page, role: 'DRIVER' | 'PASSENGER') {
  await page.route('**/api/auth/me', (route) =>
    route.fulfill({ json: { id: 'testing', username: 'demo-user', roles: [role] } }),
  );
  await page.route('**/api/auth/csrf', (route) =>
    route.fulfill({
      headers: { 'set-cookie': 'XSRF-TOKEN=tracking-test; Path=/' },
      json: { headerName: 'X-XSRF-TOKEN', token: 'masked' },
    }),
  );
  await page.route('https://tile.openstreetmap.org/**', (route) =>
    route.fulfill({
      contentType: 'image/png',
      body: Buffer.from(
        'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a0uUAAAAASUVORK5CYII=',
        'base64',
      ),
    }),
  );
}

test('passenger follows a moving position, sees stale and ended states, and stops polling', async ({
  page,
}) => {
  await session(page, 'PASSENGER');
  await page.clock.install({ time: new Date(time) });
  let state: TripLocation = {
    tripId: 21,
    tripStatus: 'IN_PROGRESS',
    locationState: 'AWAITING_POSITION',
    position: null,
  };
  let reads = 0;
  await page.route('**/api/v1/passenger/trips?*', (route) =>
    route.fulfill({
      json:
        state.tripStatus === 'IN_PROGRESS'
          ? {
              ...emptyPage,
              totalElements: 1,
              totalPages: 1,
              content: [
                {
                  id: 21,
                  routeCode: 'R1',
                  registrationNumber: 'DEMO-BUS',
                  destination: { en: 'Campus' },
                  plannedStart: time,
                  lastCapturedAt: null,
                },
              ],
            }
          : emptyPage,
    }),
  );
  await page.route(latestUrl, (route) => {
    reads++;
    return route.fulfill({ json: state });
  });
  await page.goto('/trips');
  await page.getByRole('link', { name: 'View position for DEMO-BUS' }).click();
  await expect(page.getByText('Waiting for the driver’s first position.')).toBeVisible();
  expect(reads).toBe(1);
  state = { ...state, locationState: 'FRESH', position };
  await page.clock.runFor(5100);
  const map = page.getByRole('region', { name: 'Bus location map' });
  await expect(map).toBeVisible();
  await expect(page.getByText('Live position', { exact: true })).toBeVisible();
  const marker = map.locator('.leaflet-overlay-pane path');
  await expect(marker).toHaveCount(1);
  const initialPath = await marker.getAttribute('d');
  state = { ...state, position: { ...position, latitude: 52.521 } };
  await page.clock.runFor(5100);
  await expect(marker).not.toHaveAttribute('d', initialPath!);
  await expect(marker).toHaveCount(1);
  state = { ...state, locationState: 'STALE' };
  await page.clock.runFor(5100);
  await expect(page.getByText('The last position is stale.')).toBeVisible();
  state = { ...state, tripStatus: 'COMPLETED', locationState: 'TRIP_ENDED', position: null };
  await page.clock.runFor(5100);
  await expect(page.getByText('Trip ended · Completed')).toBeVisible();
  await expect(map).toHaveCount(0);
  await expect(page.getByText('There are no active trips.')).toBeVisible();
  const endedReads = reads;
  await page.clock.fastForward(30000);
  expect(reads).toBe(endedReads);
});

test('passenger map restores from URL, reports an interrupted connection, and reflows in Arabic', async ({
  page,
}, testInfo) => {
  await session(page, 'PASSENGER');
  await page.addInitScript(() => localStorage.setItem('bus-management.language', 'ar'));
  await page.clock.install({ time: new Date(time) });
  await page.route('**/api/v1/passenger/trips?*', (route) => route.fulfill({ json: emptyPage }));
  let reads = 0;
  let fail = true;
  await page.route(latestUrl, (route) => {
    reads++;
    return fail
      ? route.fulfill({ status: 503 })
      : route.fulfill({
          json: { tripId: 21, tripStatus: 'IN_PROGRESS', locationState: 'FRESH', position },
        });
  });
  await page.goto('/trips?trip=21');
  await expect(page.getByText('انقطع الاتصال. قد يكون آخر موقع قديمًا.')).toBeVisible();
  fail = false;
  const response = page.waitForResponse((response) => response.url().endsWith('/locations/latest'));
  await page.getByRole('button', { name: 'المحاولة مجددًا' }).click();
  await response;
  const map = page.getByRole('region', { name: 'خريطة موقع الحافلة' });
  await expect(map).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('dir', 'rtl');
  await expect(page.getByRole('link', { name: 'OpenStreetMap', exact: true })).toBeVisible();
  const main = page.getByRole('main');
  expect(await main.evaluate((element) => element.scrollWidth <= element.clientWidth + 1)).toBe(
    true,
  );
  const audit = await new AxeBuilder({ page })
    .include('main')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  await testInfo.attach('axe-tracking', {
    body: JSON.stringify({ violations: audit.violations, manualReview: audit.incomplete }),
    contentType: 'application/json',
  });
  expect(audit.violations).toEqual([]);
  await page.context().setOffline(true);
  await expect(page.getByText('أنت غير متصل. قد يكون آخر موقع قديمًا.')).toBeVisible();
  await expect(map).toBeVisible();
  await page.context().setOffline(false);
  await expect(page.getByText('الموقع المباشر', { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'إغلاق الخريطة' }).click();
  await expect(page).toHaveURL(/\/trips$/);
  await expect(map).toHaveCount(0);
  await expect(page.getByRole('heading', { name: 'الرحلات الجارية' })).toBeFocused();
  const previous = reads;
  await page.clock.fastForward(15000);
  expect(reads).toBe(previous);
});

async function driverTrip(page: Page) {
  await session(page, 'DRIVER');
  const trip = {
    id: 21,
    assignmentId: 15,
    routeCode: 'R1',
    registrationNumber: 'DEMO-BUS',
    startedAt: time,
    endedAt: null,
    status: 'IN_PROGRESS',
  };
  await page.route('**/api/v1/driver/trips/21', (route) => route.fulfill({ json: trip }));
  await page.route('**/api/v1/driver/assignments?*', (route) => route.fulfill({ json: emptyPage }));
  await page.route('**/api/v1/driver/trips?*', (route) =>
    route.fulfill({ json: { ...emptyPage, totalElements: 1, totalPages: 1, content: [trip] } }),
  );
  await page.route('**/api/v1/driver/trips/21/complete', (route) =>
    route.fulfill({ json: { ...trip, status: 'COMPLETED', endedAt: time } }),
  );
  return trip;
}

test('driver opts in, throttles GPS, keeps sharing across navigation and stops after completion', async ({
  page,
}) => {
  await driverTrip(page);
  await page.clock.install({ time: new Date(time) });
  await page.addInitScript(() => {
    const state = window as Window & { gps?: (latitude: number) => void; cleared?: number };
    navigator.geolocation.watchPosition = (success) => {
      state.gps = (latitude) =>
        success({
          timestamp: Date.now(),
          coords: { latitude, longitude: 13.405, accuracy: 10 },
        } as GeolocationPosition);
      return 1;
    };
    navigator.geolocation.clearWatch = () => {
      state.gps = undefined;
      state.cleared = (state.cleared ?? 0) + 1;
    };
  });
  const uploads: unknown[] = [];
  await page.route(uploadUrl, (route) => {
    expect(route.request().headers()['x-xsrf-token']).toBe('tracking-test');
    const sample = route.request().postDataJSON();
    uploads.push(sample);
    return route.fulfill({ json: { ...sample, receivedAt: sample.capturedAt } });
  });
  await page.goto('/driver/trips/21');
  await expect(page.getByText('Location sharing is off.')).toBeVisible();
  expect(uploads).toHaveLength(0);
  await page.getByRole('button', { name: 'Share location', exact: true }).click();
  await expect(page.getByText('Waiting for a GPS fix…')).toBeVisible();
  const fix = (latitude: number) =>
    page.evaluate(
      (latitude) => (window as Window & { gps?: (value: number) => void }).gps?.(latitude),
      latitude,
    );
  await fix(52.52);
  await expect(page.getByText('Sharing location.', { exact: true })).toBeVisible();
  await fix(52.521);
  await page.clock.runFor(5300);
  await fix(52.522);
  await expect.poll(() => uploads.length).toBe(2);
  await page.getByRole('link', { name: 'Back to driver workspace' }).click();
  await expect(page).toHaveURL(/\/driver$/);
  await page.goBack();
  await expect(page.getByRole('button', { name: 'Stop sharing' })).toBeVisible();
  await page.getByRole('button', { name: 'Complete trip' }).click();
  await page
    .getByRole('region', { name: 'Complete this trip?' })
    .getByRole('button', { name: 'Complete trip' })
    .click();
  await expect(page.getByText('Trip completed.')).toBeVisible();
  await expect
    .poll(() => page.evaluate(() => (window as Window & { cleared?: number }).cleared))
    .toBe(1);
});

test('driver sees denied geolocation and can try again without uploading', async ({ page }) => {
  await driverTrip(page);
  await page.addInitScript(() => {
    navigator.geolocation.watchPosition = (_success, error) => {
      setTimeout(() => error?.({ code: 1 } as GeolocationPositionError));
      return 1;
    };
  });
  await page.route(uploadUrl, () => {
    throw new Error('Denied location must never upload');
  });
  await page.goto('/driver/trips/21');
  await page.getByRole('button', { name: 'Share location', exact: true }).click();
  await expect(page.getByText(/Location permission was denied/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Share location', exact: true })).toBeEnabled();
});
