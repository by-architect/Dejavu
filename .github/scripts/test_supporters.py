import io
import json
import unittest
from unittest.mock import patch

import supporters


def payment(name, **fields):
    return {"support_visibility": 1, "supporter_name": name, **fields}


class SupportersTest(unittest.TestCase):
    def test_members_come_first_and_public_names_appear_once(self):
        member = {"message_visibility": 1, "payer_name": "Sam", "subscription_coffee_price": "3"}
        members = [
            member,
            dict(
                member, payer_name="Jo", subscription_coffee_price="150", subscription_duration_type="yearly"
            ),
            dict(member, payer_name="Private", message_visibility=0),
        ]
        gifts = [
            payment("Ana", support_created_on="2026-11-03"),
            payment("Renée", support_created_on="2025-11-01"),
            payment("  RENÉE  ", support_created_on="2026-12-01"),
            payment("sam"),
        ]
        self.assertEqual(
            supporters.section(members, gifts),
            "**Neo** · Jo\n\n**Morpheus** · Sam\n\n**One-time supporters** · Renée · Ana",
        )

    def test_only_public_display_names(self):
        gifts = [
            payment("Private", support_visibility=0),
            {"supporter_name": "Unknown visibility"},
            payment("Hidden", support_hidden="1"),
            payment("Refunded", is_refunded=1),
            payment("Refunded", refunded_at="2026-12-12"),
            payment(None, payer_name="Billing name"),
            payment("Anonymous"),
            payment("Someone"),
            payment("private@example.com"),
        ]
        self.assertEqual(supporters.section([], gifts), "No public names to show yet.")
        gifts.append(payment("**Alex**", support_note="Note", payer_email="private@example.com"))
        self.assertEqual(supporters.section([], gifts), "**One-time supporters** · Alex")

    def run_update(self, pages):
        readme = f"Before\n{supporters.START}\nOld list\n{supporters.END}\nAfter\n"
        with (
            patch.dict("os.environ", BMC_TOKEN="test"),
            patch("sys.stdin", io.StringIO(readme)),
            patch("sys.stdout", new_callable=io.StringIO) as output,
            patch("urllib.request.urlopen", side_effect=[io.StringIO(json.dumps(page)) for page in pages]),
        ):
            supporters.main()
        return output.getvalue()

    def test_no_members_and_multiple_pages_of_gifts(self):
        updated = self.run_update(
            [
                {"error": "No subscriptions"},
                {"data": [payment("Ada")], "next_page_url": "/api/v1/supporters?page=2"},
                {"data": [payment("Bo")], "current_page": 2},
            ]
        )
        self.assertEqual(
            updated, f"Before\n{supporters.START}\n**One-time supporters** · Ada · Bo\n{supporters.END}\nAfter\n"
        )

    def test_incomplete_page_does_not_publish_partial_names(self):
        with self.assertRaises(ValueError):
            self.run_update([{"data": []}, {"data": [payment("Ada")], "last_page": 2}])

    def test_failed_request_does_not_replace_the_list(self):
        with self.assertRaises(ValueError):
            self.run_update([{"data": []}, {"error": "Unavailable"}])


if __name__ == "__main__":
    unittest.main()
