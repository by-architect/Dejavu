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


def run_snapshot(fetch, output):
    with patch.multiple(
        "sys",
        argv=["coffee.py", "--snapshot"],
        stdin=io.StringIO("test-key\n"),
        stdout=output,
    ):
        with patch.multiple(
            "coffee", current_month=lambda: "2026-12", fetch_page=fetch
        ):
            main()


class CoffeeTest(unittest.TestCase):
    def test_snapshot_writes_only_the_month_total_and_public_names(self):
        page = {
            "current_page": 1,
            "last_page": 1,
            "data": [
                coffee(1, supporter_name="Private", support_visibility=1),
                coffee(
                    2,
                    supporter_name="Ada",
                    support_visibility=1,
                    support_hidden=0,
                    support_note="Public message",
                    payer_email="ada@example.org",
                    payer_name="Billing name",
                ),
                coffee(
                    3,
                    supporter_name="Sam",
                    support_visibility=0,
                    support_hidden=0,
                    support_note="Private message",
                ),
            ],
        }
        output = io.StringIO()
        fetch = Mock(return_value=page)
        run_snapshot(fetch, output)
        fetch.assert_called_once_with("test-key", 1)
        self.assertEqual(
            json.loads(output.getvalue()),
            {
                "month": "2026-12",
                "usdCents": 1500,
                "supporters": ["Ada", "Sam"],
                "history": {},
            },
        )

    def test_only_public_names_once_per_utc_month_across_pages(self):
        def public(identifier, name, **changes):
            fields = {
                "support_visibility": "1",
                "support_hidden": "0",
                "supporter_name": name,
            }
            return coffee(identifier, **{**fields, **changes})

        pages = {
            1: [
                public(1, "  Zoë  "),
                public(2, "hidden", support_hidden=1),
                public(3, "private", support_visibility="0", support_hidden="1"),
                public(4, "Someone"),
                public(5, "anonymous"),
                public(6, "private@example.com"),
                public(7, "refunded", is_refunded=1),
            ],
            2: [
                public(1, "duplicate"),
                public(8, "zoë"),
                public(9, "last month", support_created_on="2026-12-01T00:30:00+02:00"),
                public(10, "next month", support_created_on="2027-01-01T00:00:00Z"),
                public(11, "李\n明", support_currency="EUR", support_visibility="0"),
                public(12, None, payer_name="Never use the billing name"),
            ],
        }
        snapshot = monthly_goal(
            "2026-12",
            lambda number: {
                "current_page": number,
                "last_page": 2,
                "data": pages[number],
            },
        )
        self.assertEqual(
            snapshot,
            {
                "month": "2026-12",
                "usdCents": 4000,
                "supporters": ["Zoë", "李 明"],
                "history": {"2026-11": ["last month"]},
            },
        )

    def test_new_year_moves_public_names_to_history_and_rechecks_privacy(self):
        def payment(identifier, name, **changes):
            return coffee(identifier, supporter_name=name, support_hidden=0, **changes)

        payments = [
            payment(1, "Ada", support_created_on="2025-12-01"),
            payment(2, "Ada", support_note="Private message", payer_email="a@b.co"),
            payment(3, "ada"),
            payment(4, "Bob", support_created_on="2026-11-30"),
            payment(5, "Refunded", is_refunded=1),
            payment(6, "Zero", support_coffees=0),
            payment(7, "anonymous"),
            payment(8, "private@example.org"),
            coffee(9, supporter_name="Hidden", support_hidden=1),
        ]

        def fetch(number):
            return {"current_page": number, "last_page": 1, "data": payments}

        december = monthly_goal("2026-12", fetch)
        self.assertEqual(december["supporters"], ["Ada"])
        january = monthly_goal("2027-01", fetch)
        self.assertEqual(
            january,
            {
                "month": "2027-01",
                "usdCents": 0,
                "supporters": [],
                "history": {"2026-12": ["Ada"], "2026-11": ["Bob"], "2025-12": ["Ada"]},
            },
        )
        self.assertEqual(list(january["history"]), ["2026-12", "2026-11", "2025-12"])
        self.assertEqual(monthly_goal("2027-01", fetch), january)
        payments[1]["support_hidden"] = 1
        payments[2]["refunded_at"] = "2027-01-03"
        self.assertNotIn("2026-12", monthly_goal("2027-01", fetch)["history"])

    def test_no_supporters_is_a_valid_empty_month(self):
        goal = monthly_goal("2026-12", lambda _: {"error": "No supporters"})
        self.assertEqual(
            goal, {"month": "2026-12", "usdCents": 0, "supporters": [], "history": {}}
        )

    def test_failed_snapshot_writes_nothing(self):
        output = io.StringIO()
        with self.assertRaises(SystemExit):
            run_snapshot(Mock(side_effect=OSError("offline")), output)
        self.assertEqual(output.getvalue(), "")

    def test_only_this_month_in_dollars_without_refunds_or_supporter_details(self):
        payments = [
            coffee(1, supporter_name="Private", payer_email="private@example.com"),
            coffee(2, support_created_on="2026-11-30 23:59:59"),
            coffee(3, support_created_on="2025-12-01 12:30:00"),
            coffee(4, is_refunded=1),
            coffee(5, refunded_at="2026-12-12 18:15:00"),
            coffee(6, support_currency="EUR"),
            coffee(
                7, support_created_on="2026-12-31 23:59:59", support_coffee_price="0.10"
            ),
        ]
        page = {"data": payments, "current_page": 1, "last_page": 1}
        self.assertEqual(
            monthly_goal("2026-12", lambda _: page),
            {"month": "2026-12", "usdCents": 520, "supporters": [], "history": {}},
        )
        self.assertEqual(monthly_goal("2027-01", lambda _: page)["usdCents"], 0)

    def test_all_pages_count_once_even_when_they_overlap_and_exceed_the_goal(self):
        pages = {
            1: {
                "data": [coffee(1, support_coffees=21)],
                "current_page": 1,
                "last_page": 2,
            },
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
        fetch = Mock(
            return_value={"current_page": 1, "last_page": 1, "data": [payment]}
        )
        with CoffeeServer(("127.0.0.1", 0), fetch) as server:
            thread = Thread(target=server.serve_forever)
            thread.start()
            host, port = server.server_address
            url = f"http://{host}:{port}/coffee.json"
            try:
                for _ in range(2):
                    with urlopen(url, timeout=2) as response:
                        self.assertEqual(
                            json.load(response),
                            {
                                "month": now.strftime("%Y-%m"),
                                "usdCents": 500,
                                "supporters": [],
                                "history": {},
                            },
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
