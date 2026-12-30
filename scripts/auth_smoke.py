"""Real OIDC HTTP checks against the synthetic local Keycloak realm (no password grant)."""
import base64
import hashlib
import json
import re
import secrets
import uuid
from datetime import datetime, timezone
from urllib.error import HTTPError
from urllib.parse import parse_qs, urlencode, urljoin, urlsplit
from urllib.request import Request

from local_demo_auth import Forms, LocalDemoSession


def verify_auth(base, password, registered=None):
    def new_client():
        session = LocalDemoSession(base)
        return session, session.cookies

    def send(client, path, fields=None, headers=None, json_body=None, method=None):
        return client.send(path, fields, headers, json_body, method)

    def form(body, identifier):
        parser = Forms()
        parser.feed(body)
        return next(item for item in parser.forms if item['id'] == identifier)

    def account(client):
        status, body, _ = send(client, '/api/auth/me')
        assert status == 200, (status, body)
        value = json.loads(body)
        assert set(value) == {'id', 'username', 'roles'}, value
        return value

    def verify_login_page(client, parser):
        stylesheet = next((path for path in parser.stylesheets
                           if re.search(r'/css/bus-management\.[0-9a-f]{12}\.css$', path)), None)
        assert stylesheet, 'The configured Keycloak login theme must load'
        status, css, _ = send(client, stylesheet)
        assert status == 200 and '--bms-primary:' in css, 'The theme stylesheet must be served'
        assert hashlib.sha256(css.encode()).hexdigest()[:12] in stylesheet, 'CSS URL must match its content hash'
        appearance = next((path for path in parser.scripts
                           if re.search(r'/js/appearance\.[0-9a-f]{12}\.js$', path)), None)
        assert appearance, 'The identity appearance script must load'
        status, script, _ = send(client, appearance)
        assert status == 200 and 'bus-management.appearance=' in script, 'The appearance script must be served'
        assert hashlib.sha256(script.encode()).hexdigest()[:12] in appearance, 'Script URL must match its content hash'

    def login(username):
        client, cookies = new_client()
        initial_session = None

        def verify_page(parser, cookie):
            nonlocal initial_session
            assert cookie is not None, 'Opening login must create a session'
            initial_session = cookie.value
            verify_login_page(client, parser)

        client.login(username, password, verify_page)
        session = client.cookie('JSESSIONID')
        assert session is not None and session.value != initial_session, 'Session ID must rotate on authentication'
        assert session.has_nonstandard_attr('HttpOnly')
        return client, cookies

    def verify_buses(client, cookies, role):
        api = '/api/v1/buses'
        docs_status, schema, _ = send(client, '/api/openapi')
        assert docs_status == (200 if role == 'admin' else 403)
        assert send(client, '/api/docs')[0] == (200 if role == 'admin' else 403)
        if role == 'admin':
            assert '/api/v1/buses' in json.loads(schema)['paths']
            assert send(client, '/api/swagger-ui/swagger-ui-bundle.js')[0] == 200
        assert send(client, api)[0] == (200 if role == 'admin' else 403)
        assert send(client, '/api/auth/csrf')[0] == 200
        token = next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')
        headers = {'X-XSRF-TOKEN': token}
        payload = {'registrationNumber': 'SMOKE-' + uuid.uuid4().hex[:8], 'capacity': 40, 'active': True}
        assert send(client, api, json_body=payload)[0] == 403, 'Bus creation must require CSRF'
        status, body, _ = send(client, api, headers=headers, json_body=payload)
        if role != 'admin':
            assert status == 403, 'Driver/passenger accounts must not manage buses'
            return
        assert status == 201, status
        bus = json.loads(body)
        resource = api + '/' + str(bus['id'])
        assert send(client, resource)[0] == 200
        status, duplicate, _ = send(client, api, headers=headers, json_body=payload)
        assert status == 409 and json.loads(duplicate)['code'] == 'BUS_REGISTRATION_CONFLICT'
        changed = dict(payload, capacity=45, active=False, version=bus['version'])
        status, body, _ = send(client, resource, headers=headers, json_body=changed, method='PUT')
        assert status == 200 and json.loads(body)['active'] is False
        version = json.loads(body)['version']
        assert version == bus['version'] + 1
        status, stale, _ = send(client, resource, headers=headers, json_body=changed, method='PUT')
        assert status == 409 and json.loads(stale)['code'] == 'BUS_VERSION_CONFLICT'
        assert send(client, resource + '?version=' + str(version), headers=headers, method='DELETE')[0] == 204
        assert send(client, resource)[0] == 404

    def verify_driver_profile(client, cookies, role, username):
        assert send(client, '/api/v1/drivers')[0] == (200 if role == 'admin' else 403)
        assert send(client, '/api/v1/driver/assignments')[0] == (200 if role == 'driver' else 403)
        token = next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')
        path = '/api/v1/driver/profile'
        assert send(client, path, method='PUT')[0] == 403
        headers = {'X-XSRF-TOKEN': token}
        status, body, _ = send(client, path, headers=headers, method='PUT')
        if role != 'driver':
            assert status == 403, 'Only a DRIVER session can register for assignments'
            return
        assert status == 200, status
        driver = json.loads(body)
        assert driver['username'] == username and driver['id'] > 0
        status, body, _ = send(client, path, headers=headers, method='PUT')
        assert status == 200 and json.loads(body) == driver

    identities = [(registered['username'], 'passenger')] if registered else [
        ('demo-' + role, role) for role in ['admin', 'driver', 'passenger']]
    for username, role in identities:
        client, cookies = login(username)
        current = account(client)
        assert current['roles'] == [role.upper()]
        if registered:
            assert current == registered, 'Registered identity must survive recreation/recovery'
        verify_buses(client, cookies, role)
        verify_driver_profile(client, cookies, role, username)
        assert send(client, '/api/v1/passenger/trips')[0] == (200 if role == 'passenger' else 403)
        assert send(client, '/api/v1/reports/trips')[0] == (200 if role == 'admin' else 403)
        # These intentionally nonexistent routes test the filter boundary without fake APIs.
        assert send(client, '/api/admin/auth-smoke-not-found')[0] == (404 if role == 'admin' else 403)
        assert send(client, '/api/driver/auth-smoke-not-found')[0] == (403 if role == 'passenger' else 404)
        assert send(client, '/api/auth/logout', {})[0] == 403, 'Logout must require CSRF'
        status, body, _ = send(client, '/api/auth/csrf')
        assert status == 200
        csrf = next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')
        assert json.loads(body)['headerName'] == 'X-XSRF-TOKEN'
        assert send(client, '/api/auth/logout', {}, {'X-XSRF-TOKEN': csrf})[0] == 200
        assert send(client, '/api/auth/me')[0] == 401
        _, body, _ = send(client, '/api/auth/login')
        assert 'kc-form-login' in body, 'Keycloak SSO must also be signed out'

    if registered:
        print('PASS: registered identity login after recreation/recovery')
        return registered
    client, _ = new_client()
    status, body, _ = send(client, '/api/auth/signup')
    assert status == 200
    page = form(body, 'kc-register-form')
    username = 'smoke-' + uuid.uuid4().hex[:12]
    fields = dict(page['fields'], username=username, firstName='Synthetic', lastName='Passenger',
                  email=username + '@example.test', password=password)
    fields['password-confirm'] = password
    status, body, destination = send(client, page['action'], fields)
    assert status == 200 and destination == base + '/overview', destination.split('?')[0]
    value = account(client)
    assert value['username'] == username and value['roles'] == ['PASSENGER'], value
    print('PASS: real OIDC logins, ADMIN bus CRUD, DRIVER profile, role/CSRF boundaries, session rotation, logout/SSO and passenger signup')
    return value


def verify_mobile_trips(base, password, booking_id, older_booking_id):
    client_id = 'bus-management-mobile'
    redirect = 'io.github.mohsammarraie.busmanagement.mobile:/oauth2redirect'
    oidc = '/identity/realms/bus-management/protocol/openid-connect'

    def token_for(username):
        client = LocalDemoSession(base)
        verifier = secrets.token_urlsafe(48)
        challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip('=')
        state = secrets.token_urlsafe(16)
        query = urlencode(dict(client_id=client_id, redirect_uri=redirect, response_type='code',
                               scope='openid', state=state, code_challenge=challenge, code_challenge_method='S256'))
        status, body, destination = client.send(f'{oidc}/auth?{query}')
        assert status == 200
        forms = Forms()
        forms.feed(body)
        page = next(form for form in forms.forms if form['id'] == 'kc-form-login')
        action = urljoin(destination, page['action'])
        assert action.startswith(base + '/identity/realms/bus-management/login-actions/')
        fields = dict(page['fields'], username=username, password=password)
        try:
            with client.client.open(Request(action, urlencode(fields).encode()), timeout=15):
                raise AssertionError('Expected the Android callback')
        except HTTPError as error:
            with error:
                callback = error.headers.get('Location', '')
                assert error.code == 302 and callback.partition('?')[0] == redirect
        result = parse_qs(urlsplit(callback).query)
        assert result.get('state') == [state]
        status, body, _ = client.send(oidc + '/token', dict(
            client_id=client_id, redirect_uri=redirect, grant_type='authorization_code',
            code=result['code'][0], code_verifier=verifier))
        assert status == 200, f'Mobile token exchange failed: HTTP {status}'
        return json.loads(body)

    def call(path, token, *, method='GET', expected=200, session=None, payload=None):
        client = session or LocalDemoSession(base)
        status, body, _ = client.send(path, headers={'Authorization': 'Bearer ' + token},
                                      json_body=payload, method=method)
        assert status == expected, f'{method} {path}: expected HTTP {expected}, got {status}'
        return json.loads(body) if expected == 200 else None

    driver = token_for('demo-driver')
    passenger = token_for('demo-passenger')
    account_path = '/api/auth/mobile/me'
    active_trips_path = '/api/v1/passenger/trips'
    assert call(account_path, driver['access_token']) == {'roles': ['DRIVER']}
    assert call(account_path, passenger['access_token']) == {'roles': ['PASSENGER']}
    call(account_path, passenger['id_token'], expected=401)
    call(active_trips_path, driver['access_token'], expected=403)
    call('/api/v1/driver/assignments', passenger['access_token'], expected=403)
    booking_path = f'/api/v1/driver/assignments/{booking_id}'
    start_path = booking_path + '/trips'
    assert call(booking_path, driver['access_token'])['assignment']['id'] == booking_id
    call(start_path, passenger['access_token'], method='POST', expected=403)
    call(start_path, driver['id_token'], method='POST', expected=401)

    browser_driver = LocalDemoSession(base)
    browser_driver.login('demo-driver', password)
    assert browser_driver.send(start_path, method='POST')[0] == 403
    assert browser_driver.send(account_path)[0] == 403
    call(start_path, 'invalid', method='POST', expected=401, session=browser_driver)
    assert call(booking_path, driver['access_token'])['assignment']['tripId'] is None

    started = call(start_path, driver['access_token'], method='POST')
    assert started['status'] == 'IN_PROGRESS'
    driver_first_page = call('/api/v1/driver/assignments?size=1', driver['access_token'])
    driver_second_page = call('/api/v1/driver/assignments?page=1&size=1', driver['access_token'])
    assert driver_first_page['totalElements'] == 2
    first = driver_first_page['content'][0]
    second = driver_second_page['content'][0]
    assert (first['id'], first.get('assignmentStatus')) == (booking_id, 'IN_PROGRESS'), (
        'The in-progress assignment must be first, even with an older booking')
    assert (second['id'], second.get('assignmentStatus')) == (older_booking_id, 'MISSED')
    print('PASS: mobile driver assignments rank the active trip before pagination')
    active = call(active_trips_path + '?page=0&size=1', passenger['access_token'])
    assert active['totalElements'] == 1 and active['content'][0]['id'] == started['id']
    assert {'routeCode', 'registrationNumber', 'destination'} <= active['content'][0].keys()
    assert call(start_path, driver['access_token'], method='POST')['id'] == started['id']
    trip_path = f'/api/v1/driver/trips/{started["id"]}'
    assert call(trip_path, driver['access_token'])['assignmentId'] == booking_id
    location_path = trip_path + '/locations'
    passenger_path = '/api/v1/passenger/trips/' + str(started['id']) + '/locations/latest'
    sample = dict(latitude=52.52, longitude=13.405, accuracyMeters=8,
                  capturedAt=datetime.now(timezone.utc).isoformat())
    passenger_browser = LocalDemoSession(base)
    passenger_browser.login('demo-passenger', password)

    def passenger_location():
        status, body, _ = passenger_browser.send(passenger_path)
        assert status == 200
        return json.loads(body)

    awaiting = passenger_location()
    assert awaiting['locationState'] == 'AWAITING_POSITION'
    assert call(passenger_path, passenger['access_token']) == awaiting
    call(passenger_path, driver['access_token'], expected=403)
    call(passenger_path, passenger['id_token'], expected=401)
    call(active_trips_path + '/999999999/locations/latest', passenger['access_token'], expected=404)
    assert browser_driver.send(location_path, json_body=sample)[0] == 403
    call(location_path, passenger['access_token'], method='POST', expected=403, payload=sample)
    call(location_path, driver['id_token'], method='POST', expected=401, payload=sample)
    call('/api/v1/driver/trips/999999999/locations', driver['access_token'],
         method='POST', expected=404, payload=sample)
    published = call(location_path, driver['access_token'], method='POST', payload=sample)
    observed = passenger_location()
    assert observed['locationState'] == 'FRESH' and observed['position'] == published
    assert call(passenger_path, passenger['access_token']) == observed
    call(trip_path + '/cancel', driver['access_token'], method='POST', expected=403)
    assert call(trip_path + '/complete', driver['access_token'], method='POST')['status'] == 'COMPLETED'
    assert call(booking_path, driver['access_token'])['assignment']['tripStatus'] == 'COMPLETED'
    call(location_path, driver['access_token'], method='POST', expected=409, payload=sample)
    ended = passenger_location()
    assert ended['locationState'] == 'TRIP_ENDED' and ended['position'] is None
    assert call(passenger_path, passenger['access_token']) == ended
    assert call(active_trips_path, passenger['access_token'])['content'] == []
    print('PASS: mobile account roles, passenger list and latest-position reads, and cross-role restrictions')
    print('PASS: mobile Keycloak PKCE, trip and location writes, passenger visibility and browser CSRF')
