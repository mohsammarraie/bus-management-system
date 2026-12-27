import AxeBuilder from '@axe-core/playwright';
import { expect, Page } from '@playwright/test';
import type { TripReport } from '../src/app/features/reporting/reporting.models';
import { test } from './fixtures';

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
  await page.getByLabel('Service date from').fill('2027-01-16');
  await page.getByLabel('Service date to').fill('2027-01-15');
  await page.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveText(
    'The end date must be on or after the start date.',
  );
  expect(mock.calls).toHaveLength(1);
  await page.getByLabel('Service date from').fill('2027-01-15');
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
  await expect(page.getByLabel('Service date from')).toHaveValue('2027-01-15');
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
  await expect(page.getByText('Pünktlich gestartet').first()).toBeVisible();
});
