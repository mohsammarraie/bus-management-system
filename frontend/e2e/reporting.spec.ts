import AxeBuilder from '@axe-core/playwright';
import { expect, Page } from '@playwright/test';
import type { TripReport } from '../src/app/features/reporting/reporting.models';
import { test } from './fixtures';

// The visible order is an application choice, independent of browser locale and time zone.
test.use({ locale: 'en-US', timezoneId: 'Europe/Berlin' });

const completed: TripReport = {
  id: 21,
  serviceDate: '2027-01-15',
  routeId: 4,
  routeCode: 'R1',
  busId: 3,
  registrationNumber: 'DEMO-BUS-001',
  driverId: 7,
  driverUsername: 'demo-driver',
  status: 'COMPLETED',
  plannedStart: '2027-01-15T22:40:00Z',
  plannedEnd: '2027-01-15T23:25:00Z',
  startedAt: '2027-01-15T22:44:00Z',
  endedAt: '2027-01-15T23:29:00Z',
  punctuality: 'ON_TIME',
};
const running: TripReport = {
  ...completed,
  id: 22,
  serviceDate: '2027-01-16',
  status: 'IN_PROGRESS',
  endedAt: null,
};

function slice<T>(rows: T[], query: URLSearchParams) {
  const page = Number(query.get('page') ?? 0);
  const size = Number(query.get('size') ?? 20);
  return {
    content: rows.slice(page * size, (page + 1) * size),
    page,
    size,
    totalElements: rows.length,
    totalPages: Math.ceil(rows.length / size),
  };
}

async function mockReport(page: Page, role = 'ADMIN') {
  await page.route('**/api/auth/me', (route) =>
    route.fulfill({ json: { id: 'testing', username: 'demo-user', roles: [role] } }),
  );
  await page.route('**/api/auth/csrf', (route) =>
    route.fulfill({ json: { headerName: 'X-XSRF-TOKEN', token: 'masked' } }),
  );
  const calls: URLSearchParams[] = [];
  let failed = false;
  await page.route('**/api/v1/reports/trips?*', (route) => {
    const query = new URL(route.request().url()).searchParams;
    calls.push(query);
    if (failed) return route.fulfill({ status: 503 });
    const matches = [running, completed].filter(
      (row) =>
        (!query.has('from') || row.serviceDate >= query.get('from')!) &&
        (!query.has('to') || row.serviceDate <= query.get('to')!) &&
        (['routeId', 'busId', 'driverId', 'status'] as const).every(
          (key) => !query.has(key) || String(row[key]) === query.get(key),
        ),
    );
    return route.fulfill({ json: slice(matches, query) });
  });
  for (const [path, rows] of [
    ['routes', [{ id: 4, code: 'R1' }]],
    ['buses', [{ id: 3, registrationNumber: 'DEMO-BUS-001' }]],
    ['drivers', [{ id: 7, username: 'demo-driver' }]],
  ] as const) {
    await page.route('**/api/v1/' + path + '?*', (route) =>
      route.fulfill({
        json: slice<unknown>([...rows], new URL(route.request().url()).searchParams),
      }),
    );
  }
  return {
    calls,
    fail: (value: boolean) => {
      failed = value;
    },
  };
}

test('admin combines filters on submit and restores them on reload and Back', async ({ page }) => {
  const mock = await mockReport(page);
  await page.goto('/reports');
  await expect(page.getByText('Still in progress')).toBeVisible();
  for (const [button, label] of [
    ['Choose route', 'R1'],
    ['Choose bus', 'DEMO-BUS-001'],
    ['Choose driver', 'demo-driver'],
  ]) {
    await page.getByRole('button', { name: button, exact: true }).click();
    await page.getByRole('button', { name: label, exact: true }).click();
  }
  await page.getByLabel('Service date from').fill('16.01.2027');
  await page.getByLabel('Service date to').fill('15.01.2027');
  await page.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveText(
    'The end date must be on or after the start date.',
  );
  expect(mock.calls).toHaveLength(1);
  await page.getByLabel('Service date from').fill('15.01.2027');
  await page.getByRole('combobox', { name: 'Status', exact: true }).click();
  await page.getByRole('option', { name: 'Completed', exact: true }).click();
  await page.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(page.getByText('Still in progress')).toHaveCount(0);
  await expect(page.getByText('On-time departure')).toBeVisible();
  expect(Object.fromEntries(mock.calls.at(-1)!)).toMatchObject({
    from: '2027-01-15',
    to: '2027-01-15',
    status: 'COMPLETED',
    routeId: '4',
    busId: '3',
    driverId: '7',
  });
  await page.reload();
  await expect(page.getByLabel('Service date from')).toHaveValue('15.01.2027');
  await expect(
    page.getByRole('button', { name: 'Clear Driver filter for demo-driver' }),
  ).toBeVisible();
  await page.getByRole('button', { name: 'Reset filters', exact: true }).click();
  await expect(page.getByText('Still in progress')).toBeVisible();
  await page.goBack();
  await expect(page.getByText('Still in progress')).toHaveCount(0);
  await expect(page.getByRole('combobox', { name: 'Status', exact: true })).toContainText(
    'Completed',
  );
});

test('day-first input and keyboard calendar preserve the ISO filter date', async ({ page }) => {
  const mock = await mockReport(page);
  await page.goto('/reports');
  await expect(page.getByText('Still in progress')).toBeVisible();
  const from = page.getByLabel('Service date from');
  const search = page.getByRole('button', { name: 'Search', exact: true });
  await expect(from).toHaveAttribute('placeholder', 'DD.MM.YYYY');

  for (const invalid of ['31.04.2026', '23.04.1999']) {
    await from.fill(invalid);
    await search.click();
    await expect(page.getByRole('alert')).toHaveText(
      'Enter a valid service date from 2000 to 9999.',
    );
    await expect(from).toHaveAttribute('aria-describedby', /report-date-error/);
    expect(mock.calls).toHaveLength(1);
  }

  await from.fill('23.04.2026');
  await search.click();
  await expect(page).toHaveURL(/[?&]from=2026-04-23/);
  await expect.poll(() => mock.calls.at(-1)?.get('from')).toBe('2026-04-23');
  await page.reload();
  await expect(from).toHaveValue('23.04.2026');

  await from.press('Alt+ArrowDown');
  const calendar = page.getByRole('dialog');
  await expect(calendar.getByRole('grid')).toBeVisible();
  await expect(calendar.getByRole('button', { name: '23 April 2026' })).toBeFocused();
  // Material suppresses closing while the calendar's enter animation is running.
  await page.locator('mat-datepicker-content').evaluate(async (content) => {
    await Promise.all(content.getAnimations().map((animation) => animation.finished));
  });
  await page.keyboard.press('ArrowRight');
  await page.keyboard.press('Enter');
  await expect(calendar).toHaveCount(0);
  await expect(from).toHaveValue('24.04.2026');

  await search.click();
  await expect(page).toHaveURL(/[?&]from=2026-04-24/);
  await expect.poll(() => mock.calls.at(-1)?.get('from')).toBe('2026-04-24');

  await from.fill('31.04.2026');
  await page.getByRole('button', { name: 'Reset filters', exact: true }).click();
  await expect(from).toHaveValue('');
  await expect(page).toHaveURL(/\/reports$/);
});

test('paged URLs sanitize bad inputs and support retry after a list failure', async ({ page }) => {
  const mock = await mockReport(page);
  await page.goto('/reports?size=1&routeId=0&driverId=7&driverId=8&status=UNKNOWN');
  await expect(page.getByText('Still in progress')).toBeVisible();
  expect(Object.fromEntries(mock.calls[0])).toEqual({ page: '0', size: '1' });
  await page.getByRole('button', { name: 'Next page', exact: true }).click();
  await expect(page.getByText('On-time departure')).toBeVisible();
  await expect(page).toHaveURL(/[?&]page=1/);
  mock.fail(true);
  await page.getByRole('button', { name: 'Refresh list', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('Could not load trip history');
  mock.fail(false);
  await page.getByRole('button', { name: 'Refresh list', exact: true }).click();
  await expect(page.getByText('On-time departure')).toBeVisible();
  expect(mock.calls.at(-1)?.get('page')).toBe('1');
});

test('non-admin users cannot open the report', async ({ page }) => {
  const mock = await mockReport(page, 'DRIVER');
  await page.goto('/reports');
  await expect(page).toHaveURL(/\/overview$/);
  expect(mock.calls).toHaveLength(0);
});

test('Arabic trip history reflows at 320px and passes automated accessibility checks', async ({
  page,
}, testInfo) => {
  await mockReport(page);
  await page.setViewportSize({ width: 320, height: 900 });
  await page.addInitScript(() => {
    if (!localStorage.getItem('bus-management.language')) {
      localStorage.setItem('bus-management.language', 'ar');
    }
  });
  await page.goto('/reports');
  await expect(page.getByRole('heading', { name: 'سجل الرحلات' })).toBeVisible();
  await expect(page.getByText('انطلاق في الموعد').first()).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('dir', 'rtl');
  await expect(page.getByPlaceholder('يوم.شهر.سنة')).toHaveCount(2);
  const main = page.getByRole('main');
  expect(await main.evaluate((element) => element.scrollWidth <= element.clientWidth + 1)).toBe(
    true,
  );
  const audit = await new AxeBuilder({ page })
    .include('main')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  await testInfo.attach('axe-trip-history', {
    body: JSON.stringify({ violations: audit.violations, manualReview: audit.incomplete }),
    contentType: 'application/json',
  });
  expect(audit.violations).toEqual([]);
  await page.evaluate(() => localStorage.setItem('bus-management.language', 'de'));
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Fahrtenverlauf' })).toBeVisible();
  await expect(page.getByPlaceholder('TT.MM.JJJJ')).toHaveCount(2);
  await expect(page.getByText('Pünktlich gestartet').first()).toBeVisible();
});
