"""Use the browser-style OIDC session flow against a localhost demo stack."""
from html.parser import HTMLParser
from http.cookiejar import CookieJar, DefaultCookiePolicy
import json
from urllib.error import HTTPError
from urllib.parse import urlencode, urljoin, urlsplit
from urllib.request import build_opener, HTTPCookieProcessor, HTTPRedirectHandler, Request


class Forms(HTMLParser):
    def __init__(self):
        super().__init__()
        self.forms = []
        self.stylesheets = []
        self.scripts = []
        self.current = None

    def handle_starttag(self, tag, attributes):
        attrs = dict(attributes)
        if tag == 'link' and attrs.get('rel') == 'stylesheet':
            self.stylesheets.append(attrs.get('href', ''))
        if tag == 'script' and attrs.get('src'):
            self.scripts.append(attrs.get('src', ''))
        if tag == 'form':
            self.current = {'action': attrs.get('action'), 'fields': {}, 'id': attrs.get('id')}
            self.forms.append(self.current)
        if tag == 'input' and self.current is not None and attrs.get('name'):
            if attrs.get('type') in ('hidden', 'submit'):
                self.current['fields'][attrs['name']] = attrs.get('value', '')

    def handle_endtag(self, tag):
        if tag == 'form':
            self.current = None


def local_url(url):
    address = urlsplit(url)
    if address.scheme not in ('http', 'https') or address.hostname != 'localhost' or address.username is not None:
        raise ValueError('The demo login requires a localhost URL.')
    return address


class LocalDemoCookiePolicy(DefaultCookiePolicy):
    def return_ok_secure(self, cookie, request):
        # Match the browser exception for Secure cookies on http://localhost.
        address = urlsplit(request.get_full_url())
        if address.scheme == 'http' and address.hostname == 'localhost':
            return True
        return super().return_ok_secure(cookie, request)


class LocalRedirects(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, new_url):
        local_url(new_url)
        return super().redirect_request(request, fp, code, message, headers, new_url)


class LocalDemoSession:
    def __init__(self, base):
        local_url(base)
        self.base = base
        self.cookies = CookieJar(policy=LocalDemoCookiePolicy())
        self.client = build_opener(HTTPCookieProcessor(self.cookies), LocalRedirects())

    def send(self, path, fields=None, headers=None, json_body=None, method=None):
        target = urljoin(self.base + '/', path)
        local_url(target)
        request_headers = dict(headers or {})
        data = urlencode(fields).encode() if fields is not None else None
        if json_body is not None:
            data = json.dumps(json_body).encode()
            request_headers['Content-Type'] = 'application/json'
        request = Request(target, data=data, headers=request_headers, method=method)
        try:
            response = self.client.open(request, timeout=15)
        except HTTPError as error:
            response = error
        with response:
            return response.status, response.read().decode(), response.geturl()

    def login(self, username, password, verify_page=None):
        status, body, destination = self.send('/api/auth/login')
        parser = Forms()
        parser.feed(body)
        page = next((item for item in parser.forms if item['id'] == 'kc-form-login'), None)
        if status != 200 or not page or not page['action']:
            raise RuntimeError(f'Could not open the local Keycloak login for {username} (HTTP {status}).')
        action = urljoin(destination, page['action'])
        if not local_url(action).path.startswith('/identity/realms/bus-management/login-actions/'):
            raise RuntimeError('Unexpected demo Keycloak login endpoint.')
        if verify_page:
            verify_page(parser, self.cookie('JSESSIONID'))
        fields = dict(page['fields'], username=username, password=password)
        status, _, destination = self.send(action, fields)
        if status != 200 or destination != self.base + '/overview':
            raise RuntimeError(f'Login did not complete for {username} (HTTP {status}, path {urlsplit(destination).path}).')

    def cookie(self, name):
        return next((cookie for cookie in self.cookies if cookie.name == name), None)
