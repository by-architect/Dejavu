# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

import io
import json
import unittest
from datetime import datetime, timezone
from threading import Thread
from unittest.mock import Mock, patch
from urllib.error import HTTPError
from urllib.request import urlopen

from coffee import CoffeeServer, main, monthly_goal


def coffee(identifier, **changes):
    return {
        "support_id": identifier,
        "support_coffees": 2,
        "support_coffee_price": "2.5000",
        "support_created_on": "2026-12-01 00:00:00",
        "support_currency": "USD",
        "is_refunded": None,
        **changes,
    }


class CoffeeTest(unittest.TestCase):
    def test_snapshot_writes_only_the_month_and_total(self):
        page = {
            "current_page": 1,
            "last_page": 1,
            "data": [coffee(1, supporter_name="Private", support_note="Private")],
        }
        with (
            patch("sys.argv", ["coffee.py", "--snapshot"]),
            patch("sys.stdin", io.StringIO("test-key\n")),
            patch("sys.stdout", new_callable=io.StringIO) as output,
            patch("coffee.current_month", return_value="2026-12"),
            patch("coffee.fetch_page", return_value=page) as fetch,
        ):
            main()
            fetch.assert_called_once_with("test-key", 1)
            self.assertEqual(json.loads(output.getvalue()), {"month": "2026-12", "usdCents": 500})

    def test_failed_snapshot_writes_nothing(self):
        with (
            patch("sys.argv", ["coffee.py", "--snapshot"]),
            patch("sys.stdin", io.StringIO("test-key\n")),
            patch("sys.stdout", new_callable=io.StringIO) as output,
            patch("coffee.fetch_page", side_effect=OSError("offline")),
        ):
            with self.assertRaises(SystemExit):
                main()
            self.assertEqual(output.getvalue(), "")

    def test_only_this_month_in_dollars_without_refunds_or_supporter_details(self):
        payments = [
            coffee(1, supporter_name="Private", payer_email="private@example.com"),
            coffee(2, support_created_on="2026-11-30 23:59:59"),
            coffee(3, support_created_on="2025-12-01 12:30:00"),
            coffee(4, is_refunded=1),
            coffee(5, refunded_at="2026-12-12 18:15:00"),
            coffee(6, support_currency="EUR"),
            coffee(7, support_created_on="2026-12-31 23:59:59", support_coffee_price="0.10"),
        ]
        page = {"data": payments, "current_page": 1, "last_page": 1}
        self.assertEqual(
            monthly_goal("2026-12", lambda _: page), {"month": "2026-12", "usdCents": 520}
        )
        self.assertEqual(monthly_goal("2027-01", lambda _: page)["usdCents"], 0)

    def test_all_pages_count_once_even_when_they_overlap_and_exceed_the_goal(self):
        pages = {
            1: {"data": [coffee(1, support_coffees=21)], "current_page": 1, "last_page": 2},
            2: {"data": [coffee(1), coffee(2)], "current_page": 2, "last_page": 2},
        }
        self.assertEqual(monthly_goal("2026-12", pages.get)["usdCents"], 5750)

    def test_a_failed_page_does_not_publish_a_partial_total(self):
        pages = {
            1: {"data": [coffee(1)], "current_page": 1, "last_page": 2},
            2: {"error": "unavailable"},
        }
        with self.assertRaises(KeyError):
            monthly_goal("2026-12", pages.get)

    def test_local_service_refreshes_without_exposing_payments(self):
        now = datetime.now(timezone.utc)
        payment = coffee(1, support_created_on=now.isoformat(), support_note="private")
        fetch = Mock(return_value={"current_page": 1, "last_page": 1, "data": [payment]})
        with CoffeeServer(("127.0.0.1", 0), fetch) as server:
            thread = Thread(target=server.serve_forever)
            thread.start()
            url = "http://%s:%d/coffee.json" % server.server_address
            try:
                for _ in range(2):
                    with urlopen(url, timeout=2) as response:
                        self.assertEqual(
                            json.load(response), {"month": now.strftime("%Y-%m"), "usdCents": 500}
                        )
                fetch.assert_called_once_with(1)
                server.expires = 0
                payment["support_coffees"] = 4
                with urlopen(url, timeout=2) as response:
                    self.assertEqual(json.load(response)["usdCents"], 1000)
                server.expires = 0
                fetch.side_effect = OSError("offline")
                with self.assertRaises(HTTPError) as error:
                    urlopen(url, timeout=2)
                self.assertEqual(error.exception.code, 503)
                error.exception.close()
            finally:
                server.shutdown()
                thread.join()
