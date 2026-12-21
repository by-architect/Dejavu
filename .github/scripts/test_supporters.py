import io
import json
import unittest
from unittest.mock import patch

import supporters

BASE = "https://cdn.buymeacoffee.com/uploads/profile_pictures"


def payment(name, **fields):
    return {"support_visibility": 1, "supporter_name": name, **fields}


def sponsor(number, name):
    return (
        f'<p><img src="{BASE}/{number}.png" alt="Sponsor avatar" width="48" height="48" align="middle">'
        f"&nbsp; <strong>{name}</strong></p>"
    )


def public_page(*items, page=1, more=False):
    return {
        "data": list(items),
        "meta": {"current_page": page},
        "links": {"next": "/next" if more else None},
    }


class SupportersTest(unittest.TestCase):
    def test_members_come_first_and_each_public_name_appears_once(self):
        member = {
            "message_visibility": 1,
            "payer_name": "Billing name",
            "subscription_coffee_price": "3",
            "subscription_id": 1,
        }
        members = [
            member,
            dict(
                member,
                payer_name="Jo",
                subscription_id=2,
                subscription_coffee_price="150",
                subscription_duration_type="yearly",
            ),
            dict(member, payer_name="Private", message_visibility=0, subscription_id=3),
        ]
        gifts = [
            payment("Ana", support_id=1, support_created_on="2026-11-03"),
            payment("Renée", support_id=2, support_created_on="2025-11-01"),
            payment("  RENÉE  ", support_id=3, support_created_on="2026-12-01"),
            payment("sam", support_id=4),
        ]
        profiles = {
            ("subscription_id", "1"): ("Sam", f"{BASE}/1.png"),
            ("subscription_id", "2"): ("Jo", f"{BASE}/2.png"),
            ("subscription_id", "3"): ("Private", f"{BASE}/3.png"),
            ("support_id", "1"): ("Ana", f"{BASE}/4.png"),
            ("support_id", "2"): ("Renée", f"{BASE}/5.png"),
            ("support_id", "3"): ("RENÉE", f"{BASE}/6.png"),
            ("support_id", "4"): ("sam", f"{BASE}/7.png"),
        }
        self.assertEqual(
            supporters.section(members, gifts, profiles),
            "\n".join([
                sponsor(2, "Jo"),
                sponsor(1, "Sam"),
                sponsor(5, "Renée"),
                sponsor(4, "Ana"),
            ]),
        )

    def test_only_public_supporters_with_avatars(self):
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
        for gift in gifts:
            gift["support_id"] = 1
        profiles = {("support_id", "1"): ("Alex & <Pat>", f"{BASE}/1.png")}
        gifts.append(payment("Missing picture", support_id=2))
        self.assertEqual(supporters.section([], gifts, profiles), "")
        gifts.append(
            payment(
                "**Alex**",
                support_id=1,
                support_note="Note",
                payer_email="private@example.com",
            )
        )
        self.assertEqual(
            supporters.section([], gifts, profiles),
            sponsor(1, "Alex &amp; &lt;Pat&gt;"),
        )

    @patch.dict("os.environ", BMC_TOKEN="test")
    def run_update(self, pages):
        readme = f"Before\n{supporters.START}\nOld list\n{supporters.END}\nAfter\n"
        output = io.StringIO()
        responses = [io.StringIO(json.dumps(page)) for page in pages]
        with patch.multiple("sys", stdin=io.StringIO(readme), stdout=output):
            with patch("urllib.request.urlopen", side_effect=responses) as fetch:
                supporters.main()
        request = fetch.call_args_list[0].args[0]
        self.assertEqual(
            request.full_url, f"{supporters.COFFEES}?web=1&page=1&per_page=10"
        )
        self.assertEqual(request.get_header("User-agent"), "dejavu-supporters")
        self.assertFalse(request.has_header("Authorization"))
        return output.getvalue()

    def test_no_members_and_multiple_pages_of_gifts(self):
        first = {
            "support_id": 1,
            "supporter_name": "Ada",
            "support_visibility": 1,
            "msg_hidden": 0,
            "profile_picture_url": f"{BASE}/1.png",
        }
        updated = self.run_update([
            public_page(first, more=True),
            public_page(
                dict(
                    first,
                    support_id=2,
                    supporter_name="Bo",
                    profile_picture_url=f"{BASE}/2.png",
                ),
                page=2,
            ),
            {"error": "No subscriptions"},
            {
                "data": [payment("Ada", support_id="1")],
                "next_page_url": "/api/v1/supporters?page=2",
            },
            {"data": [payment("Bo", support_id=2)], "current_page": 2},
        ])
        self.assertEqual(
            updated,
            f"Before\n{supporters.START}\n{sponsor(1, 'Ada')}\n{sponsor(2, 'Bo')}\n{supporters.END}\nAfter\n",
        )

    def test_ignore_hidden_profiles_unsafe_images_and_private_names(self):
        member = {
            "subscription_id": 7,
            "supporter_name": "  L  R  ",
            "support_visibility": 1,
            "msg_hidden": 0,
            "profile_picture_url": f"{BASE}/7.png",
        }
        page = public_page(
            member,
            dict(member, subscription_id=8, msg_hidden=1),
            dict(member, subscription_id=9, support_visibility=0),
            dict(member, subscription_id=12, supporter_name=None, payer_name="Private"),
            dict(member, subscription_id=13, supporter_name="Someone"),
            dict(member, subscription_id=14, supporter_name="Private@example.com"),
            dict(
                member,
                subscription_id=10,
                profile_picture_url="https://example.org/avatar.png",
            ),
            dict(
                member,
                subscription_id=11,
                profile_picture_url=f'{BASE}/image.png"><img src="other',
            ),
        )
        with patch(
            "urllib.request.urlopen", return_value=io.StringIO(json.dumps(page))
        ):
            self.assertEqual(
                supporters.public_profiles(),
                {("subscription_id", "7"): ("L R", f"{BASE}/7.png")},
            )

    def test_incomplete_page_does_not_publish_partial_avatars(self):
        with self.assertRaises(ValueError):
            self.run_update([public_page(more=True)])
        with self.assertRaises(ValueError):
            self.run_update([
                public_page(),
                {"data": []},
                {"data": [payment("Ada")], "last_page": 2},
            ])

    def test_failed_request_does_not_replace_the_list(self):
        with self.assertRaises(ValueError):
            self.run_update([public_page(), {"data": []}, {"error": "Unavailable"}])


if __name__ == "__main__":
    unittest.main()
