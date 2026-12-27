"""Real OIDC HTTP checks against the synthetic local Keycloak realm (no password grant)."""
import hashlib
import json
import re
import uuid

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
