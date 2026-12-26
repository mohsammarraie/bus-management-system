#!/usr/bin/env python3
"""Prepare a startable booking for the built-in local demo driver."""
import argparse
from datetime import datetime, timedelta
from getpass import getpass
import json
import os
import sys
from urllib.error import URLError
from urllib.parse import urlencode
from zoneinfo import ZoneInfo

from local_demo_auth import LocalDemoSession, local_url

BUS = 'DEMO-TRIP-BUS'
ROUTE = 'DEMO-R1'
SCHEDULES = '/api/v1/schedules'
BOOKINGS = '/api/v1/schedule-assignments'
DRIVER_BOOKINGS = '/api/v1/driver/assignments'
SERVICE_ZONE = ZoneInfo('Europe/Berlin')


def api(session, path, *, method='GET', payload=None, expected=200):
    headers = {}
    if method != 'GET':
        status, _, _ = session.send('/api/auth/csrf')
        cookie = session.cookie('XSRF-TOKEN')
        if status != 200 or cookie is None:
            raise RuntimeError(f'Could not get a CSRF cookie (HTTP {status}).')
        headers['X-XSRF-TOKEN'] = cookie.value
    status, body, _ = session.send(path, headers=headers, json_body=payload, method=method)
    if status != expected:
        try:
            code = json.loads(body).get('code')
        except (ValueError, AttributeError):
            code = None
        hint = ' Rebuild and start the current backend first.' if status == 404 else ''
        raise RuntimeError(f'{method} {path}: HTTP {status}' + (f' ({code}).' if code else '.') + hint)
    return json.loads(body)


def all_rows(session, collection, **filters):
    for page in range(10001):
        response = api(session, collection + '?' + urlencode(dict(filters, page=page, size=100)))
        yield from response['content']
        if page + 1 >= response['totalPages']:
            return
    raise RuntimeError(f'Too many results in {collection} for the demo seed.')


def seed(base, password):
    driver = LocalDemoSession(base)
    driver.login('demo-driver', password)
    profile = api(driver, '/api/v1/driver/profile', method='PUT')
    if api(driver, '/api/v1/driver/trips?status=IN_PROGRESS')['totalElements']:
        raise RuntimeError('Finish or cancel the demo driver’s active trip before preparing a new one.')

    admin = LocalDemoSession(base)
    admin.login('demo-admin', password)
    route = next((row for row in all_rows(admin, '/api/v1/routes', q=ROUTE) if row['code'] == ROUTE), None)
    if route is None or not route['active']:
        raise RuntimeError(f'Active demo route {ROUTE} is required. Run sh scripts/seed-demo-routing.sh first.')
    stop_ids = api(admin, f"/api/v1/routes/{route['id']}")['stopIds']
    if len(stop_ids) < 2:
        raise RuntimeError(f'{ROUTE} must have at least two stops.')

    bus = next((row for row in all_rows(admin, '/api/v1/buses', q=BUS)
                if row['registrationNumber'] == BUS), None)
    if bus is None:
        bus = api(admin, '/api/v1/buses', method='POST', expected=201,
                  payload={'registrationNumber': BUS, 'capacity': 40, 'active': True})
    if not bus['active']:
        raise RuntimeError(f'{BUS} is inactive. Reactivate it in Buses to use it for the demo.')

    # Departure starts in the current minute. Arrival is at least one hour later.
    now = datetime.now(SERVICE_ZONE)
    departure = now.replace(second=0, microsecond=0)
    service_date = departure.date()
    bookings = list(all_rows(admin, BOOKINGS, busId=bus['id'], serviceDate=service_date.isoformat()))
    # A previous day's overnight booking can still use the bus.
    bookings += list(all_rows(admin, BOOKINGS, busId=bus['id'],
                              serviceDate=(service_date - timedelta(days=1)).isoformat()))
    for booking in bookings:
        if (booking['routeId'] == route['id'] and booking['driverId'] == profile['id']
                and booking['tripId'] is None
                and datetime.fromisoformat(booking['startsAt']) - timedelta(minutes=30) <= now
                < datetime.fromisoformat(booking['endsAt'])):
            schedule = api(admin, f"{SCHEDULES}/{booking['scheduleId']}")
            if schedule['active']:
                return booking

    times = [departure + timedelta(minutes=index * 3) for index in range(len(stop_ids))]
    times[-1] = max(times[-1], departure + timedelta(hours=1))
    arrival = times[-1]
    # After an early finish, the same dedicated bus may still be reserved on the timetable.
    # Keep that booking intact rather than changing the times of a completed trip.
    if any(datetime.fromisoformat(row['startsAt']) <= arrival
           and datetime.fromisoformat(row['endsAt']) >= departure for row in bookings):
        raise RuntimeError(f'{BUS} already has a booking in this window. Use another bus for a second trip '
                           'or rerun the seed after its reserved window ends.')
    stop_times = [{'stopId': stop_id, 'time': time.strftime('%H:%M'),
                   'dayOffset': (time.date() - service_date).days} for stop_id, time in zip(stop_ids, times)]
    timetable = api(admin, SCHEDULES, method='POST', expected=201,
                    payload={'routeId': route['id'], 'active': True, 'stopTimes': stop_times})
    booking = api(admin, BOOKINGS, method='POST', expected=201,
                  payload={'scheduleId': timetable['id'], 'busId': bus['id'], 'serviceDate': service_date.isoformat()})
    result = api(admin, f"{BOOKINGS}/{booking['id']}/driver", method='PUT',
                 payload={'driverId': profile['id'], 'version': booking['version']})
    api(driver, f"{DRIVER_BOOKINGS}/{result['id']}")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url', default='http://localhost:8082',
                        help='local application URL (use http://localhost:4200 for host development)')
    args = parser.parse_args()
    base = args.url.rstrip('/')
    try:
        address = local_url(base)
        if address.path or address.query or address.fragment:
            raise ValueError('Provide only the local application origin.')
        password = os.environ.get('DEMO_USER_PASSWORD') or getpass('Local DEMO_USER_PASSWORD: ')
        booking = seed(base, password)
        end = datetime.fromisoformat(booking['endsAt'])
        print(f"Booking {booking['id']} is ready for demo-driver until {end:%Y-%m-%d %H:%M} UTC.")
        print(f"Start with POST {base}{DRIVER_BOOKINGS}/{booking['id']}/trips.")
    except (RuntimeError, ValueError, URLError) as error:
        sys.exit(f'Demo trip seed: {error}')


if __name__ == '__main__':
    main()
