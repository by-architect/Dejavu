# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

"""Write ByArchitect's monthly coffee total for GitHub or serve it over USB."""

import json
import sys
import time
from datetime import datetime, timezone
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.request import HTTPRedirectHandler, Request, build_opener

SUPPORTERS = "https://developers.buymeacoffee.com/api/v1/supporters"
ADDRESS = ("127.0.0.1", 38157)


class NoRedirects(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def fetch_page(token, number):
    request = Request(
        f"{SUPPORTERS}?page={number}",
        headers={"Authorization": f"Bearer {token}", "User-Agent": "Dejavu-Coffee"},
    )
    with build_opener(NoRedirects).open(request, timeout=10) as response:
        return json.load(response)


def current_month():
    return datetime.now(timezone.utc).strftime("%Y-%m")


def monthly_goal(month, fetch):
    cents = 0
    seen = set()
    number = 1
    while True:
        page = fetch(number)
        if page["current_page"] != number or not isinstance(page["data"], list):
            raise ValueError("Invalid coffee page")
        for payment in page["data"]:
            created = datetime.fromisoformat(payment["support_created_on"])
            if created.strftime("%Y-%m") != month:
                continue
            if payment.get("is_refunded") not in (None, 0, "0") or payment.get("refunded_at"):
                continue
            if payment["support_currency"] != "USD" or payment["support_id"] in seen:
                continue
            seen.add(payment["support_id"])
            amount = Decimal(payment["support_coffee_price"]) * payment["support_coffees"] * 100
            if not amount.is_finite() or amount < 0 or amount != int(amount):
                raise ValueError("Invalid coffee amount")
            cents += int(amount)
        if number == page["last_page"]:
            return {"month": month, "usdCents": cents}
        if number > page["last_page"] or not page["data"]:
            raise ValueError("Incomplete coffee page")
        number += 1


class CoffeeServer(HTTPServer):
    def __init__(self, address, fetch):
        super().__init__(address, CoffeeHandler)
        self.fetch = fetch
        self.goal = None
        self.expires = 0

    def current_goal(self):
        month = current_month()
        if not self.goal or self.goal["month"] != month or time.monotonic() >= self.expires:
            self.goal = monthly_goal(month, self.fetch)
            self.expires = time.monotonic() + 60
        return self.goal


class CoffeeHandler(BaseHTTPRequestHandler):
    timeout = 5

    def do_GET(self):
        if self.path != "/coffee.json" or self.headers.get("Host") != "%s:%d" % self.server.server_address:
            self.send_error(404)
            return
        try:
            body = json.dumps(self.server.current_goal()).encode()
        except (OSError, ValueError, KeyError, TypeError, ArithmeticError):
            self.send_error(503)
            return
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def main():
    key = sys.stdin.readline().strip()
    if not key:
        sys.exit("A Buy Me a Coffee API key is required")

    def fetch(number):
        return fetch_page(key, number)

    if sys.argv[1:] == ["--snapshot"]:
        try:
            goal = monthly_goal(current_month(), fetch)
        except (OSError, ValueError, KeyError, TypeError, ArithmeticError):
            sys.exit("Could not fetch the monthly coffee total")
        print(json.dumps(goal))
        return

    with CoffeeServer(ADDRESS, fetch) as server:
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
