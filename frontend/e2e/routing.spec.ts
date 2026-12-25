import AxeBuilder from '@axe-core/playwright';
import { expect, Page } from '@playwright/test';
import { test } from './fixtures';
import type { BusRoute, RoutingRecord, Stop } from '../src/app/features/routing/routing.models';

const name = (en: string) => ({ en, de: null, ar: null });
const admin = { id: 'routing-demo', username: 'demo-admin', roles: ['ADMIN'] };

async function setup(page: Page, role = 'ADMIN') {
  const stops: Stop[] = [
    { id: 1, name: name('Central'), active: true, version: 3 },
    { id: 2, name: { ...name('Harbour'), ar: 'الميناء' }, active: false, version: 0 },
  ];
  const routes: BusRoute[] = [
    {
      id: 7,
      code: 'R1',
      source: name('Central'),
      destination: name('Harbour'),
      active: true,
      stopIds: [1, 2],
      version: 4,
    },
  ];
  const requests: {
    method: string;
    resource: string;
    id: number;
    params: URLSearchParams;
    body: Record<string, unknown> | null;
  }[] = [];
  let stopInUse = true;
  await page.route('**/api/auth/me', (route) =>
    route.fulfill({ json: { ...admin, roles: [role] } }),
  );
  await page.route('**/api/auth/csrf', (route) =>
    route.fulfill({
      headers: { 'set-cookie': 'XSRF-TOKEN=routing-token; Path=/; SameSite=Lax' },
      json: { headerName: 'X-XSRF-TOKEN', token: 'masked' },
    }),
  );
  await page.route(/\/api\/v1\/(routes|stops)(?:\/\d+)?(?:\?|$)/, async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const [, , , resource, idText] = url.pathname.split('/');
    const rows: RoutingRecord[] = resource === 'routes' ? routes : stops;
    const id = Number(idText);
    const method = request.method();
    const body = request.postDataJSON() as Record<string, unknown> | null;
    requests.push({ method, resource, id, params: url.searchParams, body });
    if (method === 'GET' && !id) {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const active = url.searchParams.get('active');
      const filtered = rows.filter(
        (row) =>
          ('code' in row
            ? [row.code, row.source.en, row.destination.en]
            : Object.values(row.name)
          ).some((value) => value?.toLowerCase().includes(q)) &&
          (!active || active === String(row.active)),
      );
      const page = Number(url.searchParams.get('page'));
      const size = Number(url.searchParams.get('size'));
      await route.fulfill({
        json: {
          content: filtered.slice(page * size, (page + 1) * size),
          page,
          size,
          totalElements: filtered.length,
          totalPages: Math.ceil(filtered.length / size),
        },
      });
      return;
    }
    const row = rows.find((row) => row.id === id);
    if (method === 'GET') {
      await route.fulfill(
        row
          ? { json: row }
          : {
              status: 404,
              json: { code: resource === 'routes' ? 'ROUTE_NOT_FOUND' : 'STOP_NOT_FOUND' },
            },
      );
      return;
    }
    expect(request.headers()['x-xsrf-token']).toBe('routing-token');
    if (method === 'POST' && body) {
      const created = { ...body, id: 24, version: 0 } as unknown as RoutingRecord;
      rows.push(created);
      await route.fulfill({ status: 201, json: created });
    } else if (method === 'PUT' && row) {
      if (body?.['version'] !== row.version) {
        await route.fulfill({
          status: 409,
          json: {
            code: resource === 'routes' ? 'ROUTE_VERSION_CONFLICT' : 'STOP_VERSION_CONFLICT',
          },
        });
      } else {
        Object.assign(row, body, { version: row.version + 1 });
        await route.fulfill({ json: row });
      }
    } else if (method === 'DELETE' && row) {
      if (resource === 'stops' && stopInUse) {
        await route.fulfill({ status: 409, json: { code: 'STOP_IN_USE' } });
      } else {
        expect(url.searchParams.get('version')).toBe(String(row.version));
        rows.splice(rows.indexOf(row), 1);
        await route.fulfill({ status: 204 });
      }
    } else {
      await route.fulfill({ status: 500, json: { code: 'INTERNAL_ERROR' } });
    }
  });
  return {
    requests,
    stops,
    routes,
    releaseStops: () => {
      stopInUse = false;
    },
  };
}

async function action(page: Page, operation: 'Edit' | 'Delete', name: string) {
  const mobile = page.viewportSize()!.width < 700;
  const trigger = page.getByRole('button', {
    name: (mobile ? 'Actions for ' : operation + ' ') + name,
    exact: true,
  });
  await trigger.click();
  if (mobile) await page.getByRole('menuitem', { name: operation, exact: true }).click();
  return trigger;
}

test('non-admin users cannot enter either management screen', async ({ page }) => {
  const state = await setup(page, 'DRIVER');
  for (const resource of ['routes', 'stops']) {
    await page.goto('/' + resource);
    await expect(page).toHaveURL(/\/overview$/);
  }
  expect(state.requests).toHaveLength(0);
  await expect(page.getByRole('link', { name: /^(Routes|Stops)$/ })).toHaveCount(0);
});

test('stop search only submits explicitly, restores from URL and edit cancels without refreshing', async ({
  page,
}) => {
  const state = await setup(page);
  await page.goto('/stops');
  await expect(page.getByRole('cell', { name: 'Central', exact: true })).toBeVisible();
  const search = page.getByRole('textbox', { name: 'Search stops' });
  await search.fill('Harbour');
  expect(state.requests).toHaveLength(1);
  await search.press('Enter');
  await expect(page).toHaveURL(/q=Harbour/);
  await expect(page.getByRole('cell', { name: 'Harbour', exact: true })).toBeVisible();
  await expect(page.getByRole('cell', { name: 'Central', exact: true })).toHaveCount(0);
  const trigger = await action(page, 'Edit', 'Harbour');
  await expect(page).toHaveURL(/edit=2/);
  const dialog = page.getByRole('dialog', { name: 'Edit stop' });
  await expect(dialog.getByRole('textbox', { name: /Stop name · English/ })).toHaveValue('Harbour');
  await dialog.getByRole('button', { name: 'Cancel' }).click();
  await expect(page).toHaveURL(/\/stops\?q=Harbour$/);
  await expect(trigger).toBeFocused();
  expect(state.requests.filter((entry) => !entry.id)).toHaveLength(2);
  await page.reload();
  await expect(search).toHaveValue('Harbour');
  await expect(page.getByRole('cell', { name: 'Harbour', exact: true })).toBeVisible();
});

test('admin creates, updates and deletes a stop using its latest version', async ({ page }) => {
  const state = await setup(page);
  await page.goto('/stops');
  await page.getByRole('button', { name: 'Add stop', exact: true }).click();
  let dialog = page.getByRole('dialog', { name: 'Add stop' });
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(dialog.getByText('This field is required.')).toBeVisible();
  await dialog.getByRole('textbox', { name: /Stop name · English/ }).fill('Airport');
  await dialog.getByRole('textbox', { name: /Stop name · German/ }).fill('Flughafen');
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByText('Stop added.', { exact: true })).toBeVisible();
  expect(state.requests.find((r) => r.method === 'POST')?.body).toEqual({
    name: { en: 'Airport', de: 'Flughafen', ar: null },
    active: true,
  });
  await action(page, 'Edit', 'Airport');
  dialog = page.getByRole('dialog', { name: 'Edit stop' });
  await expect(dialog.getByRole('textbox', { name: /Stop name · English/ })).toHaveValue('Airport');
  await dialog.getByRole('textbox', { name: /Stop name · English/ }).fill('Airport terminal');
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByText('Stop updated.', { exact: true })).toBeVisible();
  expect(state.requests.find((r) => r.method === 'PUT')?.body?.['version']).toBe(0);
  await action(page, 'Delete', 'Airport terminal');
  dialog = page.getByRole('dialog', { name: 'Delete stop' });
  await dialog.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(dialog.getByRole('alert')).toContainText('This stop is used by a route.');
  state.releaseStops();
  await dialog.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.getByText('Stop deleted.', { exact: true })).toBeVisible();
  await expect(page.getByRole('cell', { name: 'Airport terminal', exact: true })).toHaveCount(0);
});

test('route editor restores saved order, supports keyboard ordering and reloads a version conflict explicitly', async ({
  page,
}) => {
  const state = await setup(page);
  await page.goto('/routes?edit=7&q=R1');
  const dialog = page.getByRole('dialog', { name: 'Edit route' });
  const ordered = dialog.getByRole('list', { name: 'Stops in travel order' });
  await expect(ordered.getByRole('listitem')).toHaveText([/Central/, /Harbour/]);
  const move = dialog.getByRole('button', { name: 'Move Harbour up' });
  await move.focus();
  await page.keyboard.press('Enter');
  await expect(ordered.getByRole('listitem')).toHaveText([/Harbour/, /Central/]);
  state.routes[0].version = 5;
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(dialog.getByRole('alert')).toContainText('This route changed.');
  await expect(dialog.getByRole('button', { name: 'Save', exact: true })).toBeDisabled();
  await dialog.getByRole('button', { name: 'Reload latest details' }).click();
  await expect(ordered.getByRole('listitem')).toHaveText([/Central/, /Harbour/]);
  await dialog.getByRole('button', { name: 'Remove Central', exact: true }).click();
  await dialog.getByRole('button', { name: 'Add Central to route', exact: true }).click();
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByText('Route updated.', { exact: true })).toBeVisible();
  await expect(page).toHaveURL(/\/routes\?q=R1$/);
  expect(
    state.requests
      .filter((r) => r.method === 'PUT')
      .map((r) => [r.body?.['version'], r.body?.['stopIds']]),
  ).toEqual([
    [4, [2, 1]],
    [5, [2, 1]],
  ]);
});

test('Arabic route editor keeps English fallback and passes automated accessibility checks', async ({
  page,
}, testInfo) => {
  await setup(page);
  await page.addInitScript(() => localStorage.setItem('bus-management.language', 'ar'));
  await page.goto('/routes?edit=7');
  const dialog = page.getByRole('dialog', { name: 'تعديل المسار' });
  await expect(dialog.getByRole('button', { name: 'نقل Central للأسفل' })).toBeVisible();
  await expect(dialog.getByRole('button', { name: 'نقل الميناء للأعلى' })).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('dir', 'rtl');
  expect(await dialog.evaluate((element) => element.scrollWidth <= element.clientWidth + 1)).toBe(
    true,
  );
  const audit = await new AxeBuilder({ page })
    .include('[role="dialog"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  await testInfo.attach('axe-routing-dialog', {
    body: JSON.stringify({ violations: audit.violations, manualReview: audit.incomplete }),
    contentType: 'application/json',
  });
  expect(audit.violations).toEqual([]);
});
