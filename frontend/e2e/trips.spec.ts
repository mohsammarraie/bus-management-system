import AxeBuilder from '@axe-core/playwright';
import { expect, Page } from '@playwright/test';
import type { Assignment } from '../src/app/features/scheduling/scheduling.models';
import type { DriverAssignment, Trip } from '../src/app/features/trips/trip.models';
import { test } from './fixtures';

const now = new Date('2027-01-15T22:45:00Z');
const booking: Assignment = {
  id: 15,
  scheduleId: 11,
  routeId: 4,
  routeCode: 'R1',
  busId: 3,
  registrationNumber: 'DEMO-TRIP-BUS',
  version: 2,
  timeZone: 'Europe/Berlin',
  serviceDate: '2027-01-15',
  startsAt: '2027-01-15T22:40:00Z',
  endsAt: '2027-01-15T23:25:00Z',
  driverId: 7,
  driverUsername: 'demo-driver',
  tripId: null,
  tripStatus: null,
};
const driver = { id: 7, username: 'demo-driver' };
const detail: Omit<DriverAssignment, 'assignment'> = {
  earliestStart: '2027-01-15T22:10:00Z',
  stopTimes: [
    { stopId: 9, name: { en: 'Campus', de: 'Campus', ar: null }, time: '23:40', dayOffset: 0 },
    {
      stopId: 2,
      name: { en: 'Central', de: null, ar: 'المحطة المركزية' },
      time: '00:25',
      dayOffset: 1,
    },
  ],
};

async function mockApi(page: Page, role = 'DRIVER', assigned = true) {
  const row = {
    ...booking,
    driverId: assigned ? driver.id : null,
    driverUsername: assigned ? driver.username : null,
  };
  const writes: { path: string; body: Record<string, unknown> | null }[] = [];
  let trip: Trip | null = null;
  let conflict = false;
  let lostResponse = false;
  await page.clock.setFixedTime(now);
  await page.route('**/api/auth/me', (route) =>
    route.fulfill({
      json: { id: 'test-subject', username: 'demo-' + role.toLowerCase(), roles: [role] },
    }),
  );
  await page.route('**/api/auth/csrf', (route) =>
    route.fulfill({
      headers: { 'set-cookie': 'XSRF-TOKEN=mock-trips; Path=/; SameSite=Lax' },
      json: { headerName: 'X-XSRF-TOKEN', token: 'masked' },
    }),
  );
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    const pageIndex = Number(url.searchParams.get('page') ?? 0);
    const size = Number(url.searchParams.get('size') ?? 20);
    const paged = (rows: unknown[]) => ({
      content: rows.slice(pageIndex * size, (pageIndex + 1) * size),
      page: pageIndex,
      size,
      totalPages: Math.ceil(rows.length / size),
      totalElements: rows.length,
    });
    if (request.method() === 'GET') {
      if (path === '/api/v1/drivers') {
        const directory = Array.from({ length: 10 }, (_, index) => ({
          id: index + 10,
          username: 'other-' + index,
        }));
        return route.fulfill({ json: paged([...directory, driver]) });
      }
      if (path === '/api/v1/schedule-assignments') return route.fulfill({ json: paged([row]) });
      if (path === '/api/v1/schedule-assignments/15') return route.fulfill({ json: row });
      if (path === '/api/v1/driver/assignments') {
        const date = url.searchParams.get('serviceDate');
        return route.fulfill({
          json: paged(row.driverId && (!date || date === row.serviceDate) ? [row] : []),
        });
      }
      if (path === '/api/v1/driver/assignments/15')
        return route.fulfill({ json: { ...detail, assignment: row } });
      if (path === '/api/v1/driver/trips')
        return route.fulfill({ json: paged(trip?.status === 'IN_PROGRESS' ? [trip] : []) });
      if (path === '/api/v1/driver/trips/21' && trip) return route.fulfill({ json: trip });
      return route.fulfill({ status: 404, json: { code: 'ASSIGNMENT_NOT_FOUND' } });
    }

    expect(request.headers()['x-xsrf-token']).toBe('mock-trips');
    const body = request.postDataJSON() as Record<string, unknown> | null;
    writes.push({ path, body });
    if (path.endsWith('/profile')) return route.fulfill({ json: driver });
    if (path === '/api/v1/schedule-assignments/15/driver') {
      if (conflict || body?.['version'] !== row.version) {
        conflict = false;
        return route.fulfill({ status: 409, json: { code: 'ASSIGNMENT_VERSION_CONFLICT' } });
      }
      row.driverId = body?.['driverId'] as number | null;
      row.driverUsername = row.driverId === null ? null : driver.username;
      row.version += 1;
      return route.fulfill({ json: row });
    }
    if (path.endsWith('/assignments/15/trips')) {
      trip = {
        id: 21,
        assignmentId: row.id,
        routeCode: row.routeCode,
        registrationNumber: row.registrationNumber,
        serviceDate: row.serviceDate,
        plannedStart: row.startsAt,
        plannedEnd: row.endsAt,
        status: 'IN_PROGRESS',
        startedAt: now.toISOString(),
        endedAt: null,
      };
      row.tripId = trip.id;
      row.tripStatus = trip.status;
      if (lostResponse) {
        lostResponse = false;
        return route.abort();
      }
      return route.fulfill({ json: trip });
    }
    if (trip && (path.endsWith('/complete') || path.endsWith('/cancel'))) {
      trip = {
        ...trip,
        status: path.endsWith('/complete') ? 'COMPLETED' : 'CANCELLED',
        endedAt: now.toISOString(),
      };
      row.tripStatus = trip.status;
      return route.fulfill({ json: trip });
    }
    return route.fulfill({ status: 404, json: { code: 'TRIP_NOT_FOUND' } });
  });
  return {
    row,
    writes,
    conflictNext: () => {
      conflict = true;
      row.version += 1;
    },
    loseStartResponse: () => {
      lostResponse = true;
    },
  };
}

test('admin can page the driver picker, recover a stale version, and clear the assignment', async ({
  page,
}) => {
  const mock = await mockApi(page, 'ADMIN', false);
  await page.goto('/schedule-assignments');
  const row = page.getByRole('row').filter({ hasText: booking.registrationNumber });
  const open = async () => {
    if (page.viewportSize()!.width < 700) {
      await row.getByRole('button', { name: /Actions for/ }).click();
      await page.getByRole('menuitem', { name: 'Assign driver' }).click();
    } else await row.getByRole('button', { name: /Assign driver for/ }).click();
    return page.getByRole('dialog', { name: 'Assign driver' });
  };
  const pickDriver = async (dialog: Awaited<ReturnType<typeof open>>) => {
    await dialog.getByRole('button', { name: 'Choose driver' }).click();
    await dialog.getByRole('button', { name: 'Next page' }).click();
    await dialog.getByRole('button', { name: driver.username, exact: true }).click();
  };
  const dialog = await open();
  await pickDriver(dialog);
  mock.conflictNext();
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(dialog.getByRole('alert')).toContainText('assignment changed');
  await expect(dialog.getByRole('button', { name: 'Save', exact: true })).toBeDisabled();
  await dialog.getByRole('button', { name: 'Reload latest details' }).click();
  await pickDriver(dialog);
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(row).toContainText(driver.username);
  expect(mock.writes.at(-1)?.body).toEqual({ driverId: driver.id, version: 3 });
  const reopened = await open();
  await reopened.getByRole('button', { name: 'Clear driver' }).click();
  await reopened.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(row).toContainText('No driver assigned');
  expect(mock.writes.at(-1)?.body).toEqual({ driverId: null, version: 4 });
});

for (const action of ['Complete trip', 'Cancel trip'] as const) {
  test(`driver starts, resumes after reload and confirms ${action.toLowerCase()}`, async ({
    page,
  }) => {
    const mock = await mockApi(page);
    await page.goto('/driver');
    await page.getByRole('link', { name: /Open booking for R1/ }).click();
    await expect(page.getByRole('heading', { name: 'Booking details' })).toBeFocused();
    await expect(page.getByText('Next day')).toBeVisible();
    await page.getByRole('button', { name: 'Start trip' }).click();
    await expect(page.getByRole('status')).toHaveText('Trip started.');
    await page.goto('/driver?serviceDate=2027-01-16');
    await expect(page.getByText('No bookings match this view.')).toBeVisible();
    await page.reload();
    await page.getByRole('link', { name: 'Resume trip' }).click();
    await expect(page).toHaveURL(/\/driver\/trips\/21$/);
    await page.getByRole('button', { name: action }).click();
    await page.getByRole('button', { name: 'Keep trip running' }).click();
    expect(mock.writes).toHaveLength(1);
    await page.getByRole('button', { name: action }).click();
    await page
      .getByRole('region')
      .filter({ hasText: /this trip\?/i })
      .getByRole('button', { name: action })
      .click();
    const feedback = action === 'Complete trip' ? 'Trip completed.' : 'Trip cancelled.';
    await expect(page.getByRole('status').filter({ hasText: feedback })).toBeVisible();
    expect(mock.writes).toHaveLength(2);
  });
}

test('an uncertain start loads the saved trip without replaying the POST', async ({ page }) => {
  const mock = await mockApi(page);
  mock.loseStartResponse();
  await page.goto('/driver/bookings/15');
  await page.getByRole('button', { name: 'Start trip' }).click();
  await expect(page.getByRole('alert')).toContainText('could not confirm');
  await expect(page.getByRole('button', { name: 'Start trip' })).toBeDisabled();
  await page.getByRole('button', { name: 'Reload latest details' }).click();
  await expect(page.getByRole('link', { name: 'Resume trip' })).toBeVisible();
  expect(mock.writes).toHaveLength(1);
});

test('driver date filter rejects invalid input and restores a day-first date', async ({ page }) => {
  await mockApi(page);
  await page.goto('/driver');
  const date = page.getByLabel('Service date');
  const search = page.getByRole('button', { name: 'Search', exact: true });
  await date.fill('31.04.2027');
  await search.click();
  await expect(page.getByRole('alert')).toHaveText('Enter a valid service date from 2000 to 9999.');
  await expect(page).toHaveURL(/\/driver$/);

  await date.fill('15.01.2027');
  await search.click();
  await expect(page).toHaveURL(/serviceDate=2027-01-15/);
  await page.reload();
  await expect(date).toHaveValue('15.01.2027');

  await date.fill('31.04.2027');
  await page.getByRole('button', { name: 'Reset filters', exact: true }).click();
  await expect(date).toHaveValue('');
  await expect(page).toHaveURL(/\/driver$/);
});

test('a driver can register before receiving bookings', async ({ page }) => {
  const mock = await mockApi(page, 'DRIVER', false);
  await page.goto('/driver');
  await page.getByRole('button', { name: 'Register driver profile' }).click();
  await expect(page.getByText('Driver profile registered.')).toBeVisible();
  expect(mock.writes).toEqual([{ path: '/api/v1/driver/profile', body: null }]);
});

test('driver booking honors the start window and reflows in Arabic', async ({ page }, testInfo) => {
  await mockApi(page);
  await page.clock.setFixedTime(new Date('2027-01-15T23:25:00Z'));
  await page.addInitScript(() => localStorage.setItem('bus-management.language', 'ar'));
  await page.goto('/driver/bookings/15');
  await expect(page.locator('html')).toHaveAttribute('dir', 'rtl');
  await expect(page.getByRole('button', { name: 'بدء الرحلة' })).toBeDisabled();
  await expect(page.getByText('المحطة المركزية')).toBeVisible();
  const main = page.getByRole('main');
  expect(await main.evaluate((element) => element.scrollWidth <= element.clientWidth + 1)).toBe(
    true,
  );
  const audit = await new AxeBuilder({ page })
    .include('main')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  await testInfo.attach('axe-driver-booking', {
    body: JSON.stringify({ violations: audit.violations, manualReview: audit.incomplete }),
    contentType: 'application/json',
  });
  expect(audit.violations).toEqual([]);
});
