import AxeBuilder from '@axe-core/playwright';
import { expect, Page } from '@playwright/test';
import { test } from './fixtures';
import type { Assignment, Schedule } from '../src/app/features/scheduling/scheduling.models';

const north = { en: 'North Campus', de: 'Nordcampus', ar: null };
const station = { en: 'Central', de: null, ar: 'المحطة المركزية' };
const route = {
  id: 4,
  code: 'R1',
  active: true,
  source: north,
  destination: station,
  stopIds: [9, 2],
  version: 0,
};
const buses = [
  { id: 3, registrationNumber: 'DEMO-BUS-001', active: true, capacity: 30, version: 0 },
];
const timetable: Schedule = {
  id: 11,
  routeId: 4,
  routeCode: 'R1',
  active: true,
  version: 1,
  timeZone: 'Europe/Berlin',
  stopTimes: [
    { stopId: 9, name: north, time: '23:40', dayOffset: 0 },
    { stopId: 2, name: station, time: '00:25', dayOffset: 1 },
  ],
};
const booking: Assignment = {
  id: 15,
  scheduleId: 11,
  routeId: 4,
  routeCode: 'R1',
  busId: 3,
  registrationNumber: 'DEMO-BUS-001',
  version: 2,
  timeZone: 'Europe/Berlin',
  serviceDate: '2027-01-15',
  startsAt: '2027-01-15T22:40:00Z',
  endsAt: '2027-01-15T23:25:00Z',
  driverId: null,
  driverUsername: null,
  tripId: null,
  tripStatus: null,
};

async function mockApi(page: Page, role = 'ADMIN') {
  const calls: {
    method: string;
    path: string;
    body: Record<string, unknown> | null;
    params: URLSearchParams;
  }[] = [];
  const schedules = [structuredClone(timetable)];
  const assignments = [structuredClone(booking)];
  let conflict: string | null = null;
  await page.route('**/api/auth/me', (request) =>
    request.fulfill({ json: { id: 'test', username: 'admin', roles: [role] } }),
  );
  await page.route('**/api/auth/csrf', (request) =>
    request.fulfill({
      headers: { 'set-cookie': 'XSRF-TOKEN=mock-scheduling; Path=/; SameSite=Lax' },
      json: { headerName: 'X-XSRF-TOKEN', token: 'masked' },
    }),
  );
  await page.route('**/api/v1/**', async (request) => {
    const url = new URL(request.request().url());
    const method = request.request().method();
    const [, , , resource, id] = url.pathname.split('/');
    const body = request.request().postDataJSON() as Record<string, unknown> | null;
    calls.push({ method, path: url.pathname, body, params: url.searchParams });
    if (method === 'GET') {
      let rows: unknown[];
      if (resource === 'schedules')
        rows = schedules.filter(
          (item) =>
            (!id || item.id === Number(id)) &&
            (!url.searchParams.has('routeId') ||
              item.routeId === Number(url.searchParams.get('routeId'))),
        );
      else if (resource === 'schedule-assignments')
        rows = assignments.filter(
          (item) =>
            (!id || item.id === Number(id)) &&
            (!url.searchParams.has('serviceDate') ||
              item.serviceDate === url.searchParams.get('serviceDate')),
        );
      else if (resource === 'routes') rows = [route];
      else if (resource === 'stops')
        rows = [{ id: Number(id), name: id === '9' ? north : station, version: 0, active: true }];
      else rows = buses;
      const size = Number(url.searchParams.get('size') ?? 20);
      const page = Number(url.searchParams.get('page') ?? 0);
      await request.fulfill({
        json: id
          ? rows[0]
          : {
              content: rows.slice(page * size, (page + 1) * size),
              page,
              size,
              totalPages: Math.ceil(rows.length / size),
              totalElements: rows.length,
            },
      });
      return;
    }
    expect(request.request().headers()['x-xsrf-token']).toBe('mock-scheduling');
    if (conflict) {
      const code = conflict;
      conflict = null;
      await request.fulfill({ status: 409, json: { code } });
      return;
    }
    if (method === 'DELETE') {
      expect(url.searchParams.get('version')).toBe(String(assignments[0].version));
      assignments.splice(0, 1);
      await request.fulfill({ status: 204 });
      return;
    }
    if (resource === 'schedules') {
      const rows = body?.['stopTimes'] as Schedule['stopTimes'];
      const saved = {
        ...timetable,
        ...body,
        id: method === 'POST' ? 12 : Number(id),
        stopTimes: rows.map((row) => ({ ...row, name: row.stopId === 9 ? north : station })),
      };
      if (method === 'POST') schedules.push(saved);
      await request.fulfill({ status: method === 'POST' ? 201 : 200, json: saved });
    } else {
      const saved = { ...booking, ...body, id: method === 'POST' ? 16 : Number(id) };
      if (method === 'POST') assignments.push(saved);
      else assignments[0] = saved;
      await request.fulfill({ status: method === 'POST' ? 201 : 200, json: saved });
    }
  });
  return {
    calls,
    schedules,
    assignments,
    failNextWrite: (code: string) => {
      conflict = code;
    },
  };
}

async function action(page: Page, label: string, operation: 'Edit' | 'Release bus') {
  if (page.viewportSize()!.width < 700) {
    await page.getByRole('button', { name: 'Actions for ' + label, exact: true }).click();
    await page.getByRole('menuitem', { name: operation, exact: true }).click();
  } else {
    await page
      .getByRole('button', {
        name: (operation === 'Edit' ? 'Edit ' : 'Delete ') + label,
        exact: true,
      })
      .click();
  }
}

test('admin creates an overnight timetable in route order and submits only editable fields', async ({
  page,
}) => {
  const mock = await mockApi(page);
  await page.goto('/schedules');
  await page.getByRole('button', { name: 'Add timetable', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Add timetable' });
  await dialog.getByRole('button', { name: 'Choose route' }).click();
  await dialog.getByRole('button', { name: 'R1', exact: true }).click();
  const start = dialog.getByLabel('Time at North Campus');
  await expect(start).toBeVisible();
  await start.fill('23:40');
  await dialog.getByLabel('Time at Central').fill('00:25');
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(dialog.getByRole('alert')).toContainText('Times must increase');
  expect(mock.calls.filter((call) => call.method === 'POST')).toHaveLength(0);
  await dialog.getByRole('combobox', { name: 'Day at Central' }).focus();
  await page.keyboard.press('Enter');
  await page.getByRole('option', { name: 'Next day', exact: true }).click();
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByText('Timetable added.', { exact: true })).toBeVisible();
  expect(mock.calls.find((call) => call.method === 'POST')?.body).toEqual({
    routeId: 4,
    active: true,
    stopTimes: [
      { stopId: 9, time: '23:40', dayOffset: 0 },
      { stopId: 2, time: '00:25', dayOffset: 1 },
    ],
  });
});

test('assignment overview preserves the date filter, shows the overnight window, and permits conflict recovery', async ({
  page,
}) => {
  const mock = await mockApi(page);
  await page.goto('/schedule-assignments?serviceDate=2027-01-15');
  await expect(page.getByLabel('Service date', { exact: true })).toHaveValue('15.01.2027');
  const row = page.getByRole('row').filter({ hasText: 'DEMO-BUS-001' });
  await expect(row).toContainText(/16 Jan 2027/);
  await page.reload();
  await expect(row).toBeVisible();
  await action(page, 'R1 · #15', 'Edit');
  const dialog = page.getByRole('dialog', { name: 'Edit assignment' });
  const date = dialog.getByLabel('Service date');
  await expect(date).toHaveValue('15.01.2027');
  await date.fill('16.01.2027');
  mock.failNextWrite('BUS_ASSIGNMENT_CONFLICT');
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(dialog.getByRole('alert')).toContainText('overlaps or touches');
  await expect(date).toHaveValue('16.01.2027');
  mock.assignments[0].version = 3;
  mock.failNextWrite('ASSIGNMENT_VERSION_CONFLICT');
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(dialog.getByRole('button', { name: 'Save' })).toBeDisabled();
  await dialog.getByRole('button', { name: 'Reload latest details' }).click();
  await expect(date).toHaveValue('15.01.2027');
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Assignment updated.')).toBeVisible();
  expect(mock.calls.filter((call) => call.method === 'PUT').at(-1)?.body).toEqual({
    busId: 3,
    serviceDate: '2027-01-15',
    version: 3,
  });
  await action(page, 'R1 · #15', 'Release bus');
  await page
    .getByRole('dialog', { name: 'Release assignment' })
    .getByRole('button', { name: 'Release bus' })
    .click();
  await expect(page.getByText('Bus released.')).toBeVisible();
});

test('admin can book a bus for a timetable and filter assignments by bus and date', async ({
  page,
}) => {
  const mock = await mockApi(page);
  await page.goto('/schedule-assignments');
  await page.getByRole('button', { name: 'Assign bus', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Assign bus' });
  await dialog.getByRole('button', { name: 'Choose timetable' }).click();
  await dialog.getByRole('button', { name: 'R1 · 23:40 · #11' }).click();
  await dialog.getByRole('button', { name: 'Choose bus' }).click();
  await dialog.getByRole('button', { name: 'DEMO-BUS-001' }).click();
  const date = dialog.getByLabel('Service date');
  await date.fill('31.04.2027');
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(dialog.getByRole('alert')).toHaveText(
    'Enter a valid service date from 2000 to 9999.',
  );
  expect(mock.calls.some((call) => call.method === 'POST')).toBe(false);
  await date.fill('16.01.2027');
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Bus assigned.')).toBeVisible();
  expect(mock.calls.find((call) => call.method === 'POST')?.body).toEqual({
    busId: 3,
    scheduleId: 11,
    serviceDate: '2027-01-16',
  });
  await page.getByRole('button', { name: 'Choose bus' }).click();
  await page.getByRole('button', { name: 'DEMO-BUS-001' }).click();
  await page.getByLabel('Service date', { exact: true }).fill('16.01.2027');
  await page.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(page).toHaveURL(/busId=3&serviceDate=2027-01-16/);
  await expect(page.getByRole('row').filter({ hasText: 'DEMO-BUS-001' })).toHaveCount(1);
});

test('driver cannot open the scheduling pages', async ({ page }) => {
  const mock = await mockApi(page, 'DRIVER');
  for (const resource of ['schedules', 'schedule-assignments']) {
    await page.goto('/' + resource);
    await expect(page).toHaveURL(/\/overview$/);
  }
  expect(mock.calls).toHaveLength(0);
});

test('Arabic timetable editing uses localized stop names and English fallback', async ({
  page,
}, testInfo) => {
  await mockApi(page);
  await page.addInitScript(() => localStorage.setItem('bus-management.language', 'ar'));
  await page.goto('/schedules');
  const row = page.getByRole('row').filter({ hasText: 'R1' });
  if (page.viewportSize()!.width < 700) {
    await row.getByRole('button').click();
    await page.getByRole('menuitem', { name: 'تعديل', exact: true }).click();
  } else {
    await row.getByRole('button', { name: /تعديل/ }).click();
  }
  const dialog = page.getByRole('dialog', { name: 'تعديل الجدول' });
  await expect(dialog.getByLabel('الوقت في North Campus')).toHaveValue('23:40');
  await expect(dialog.getByLabel('الوقت في المحطة المركزية')).toHaveValue('00:25');
  await expect(page.locator('html')).toHaveAttribute('dir', 'rtl');
  expect(await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth + 1)).toBe(true);
  const audit = await new AxeBuilder({ page })
    .include('[role="dialog"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  await testInfo.attach('axe-scheduling-dialog', {
    body: JSON.stringify({ violations: audit.violations, manualReview: audit.incomplete }),
    contentType: 'application/json',
  });
  expect(audit.violations).toEqual([]);
});
