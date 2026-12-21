import io
import json
import unittest
from unittest.mock import patch

import supporters

BASE = "https://cdn.buymeacoffee.com/uploads/profile_pictures"


def payment(name, **fields):
    return {"support_visibility": 1, "supporter_name": name, **fields}


def avatar(number):
    return (
        f'<img src="{BASE}/{number}.png" alt="Sponsor avatar" width="48" height="48">'
    )


def public_page(*items, page=1, more=False):
    return {
        "data": list(items),
        "meta": {"current_page": page},
        "links": {"next": "/next" if more else None},
    }


class SupportersTest(unittest.TestCase):
    def test_members_come_first_and_only_avatars_appear_once(self):
        member = {
            "message_visibility": 1,
            "payer_name": "Sam",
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
        avatars = {("subscription_id", str(i)): f"{BASE}/{i}.png" for i in range(1, 4)}
        avatars.update({
            ("support_id", str(i)): f"{BASE}/{i + 3}.png" for i in range(1, 5)
        })
        self.assertEqual(
            supporters.section(members, gifts, avatars),
            "\n".join(avatar(i) for i in [2, 1, 5, 4]),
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
        avatars = {("support_id", "1"): f"{BASE}/1.png"}
        gifts.append(payment("Missing picture", support_id=2))
        self.assertEqual(supporters.section([], gifts, avatars), "")
        gifts.append(
            payment(
                "**Alex**",
                support_id=1,
                support_note="Note",
                payer_email="private@example.com",
            )
        )
        self.assertEqual(supporters.section([], gifts, avatars), avatar(1))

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
            "support_visibility": 1,
            "msg_hidden": 0,
            "profile_picture_url": f"{BASE}/1.png",
        }
        updated = self.run_update([
            public_page(first, more=True),
            public_page(
                dict(first, support_id=2, profile_picture_url=f"{BASE}/2.png"), page=2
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
            f"Before\n{supporters.START}\n{avatar(1)}\n{avatar(2)}\n{supporters.END}\nAfter\n",
        )

    def test_ignore_hidden_and_unsafe_images(self):
        member = {
            "subscription_id": 7,
            "support_visibility": 1,
            "msg_hidden": 0,
            "profile_picture_url": f"{BASE}/7.png",
        }
        page = public_page(
            member,
            dict(member, subscription_id=8, msg_hidden=1),
            dict(member, subscription_id=9, support_visibility=0),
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
                supporters.public_avatars(), {("subscription_id", "7"): f"{BASE}/7.png"}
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
