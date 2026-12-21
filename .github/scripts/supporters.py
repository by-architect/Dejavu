#!/usr/bin/env python3
"""Writes public Buy Me a Coffee avatars and display names to Dejavu's README.

Usage: supporters.py < README.md > README.new.md
Matches active memberships and gifts from the authenticated API to public profiles by ID.
Memberships are grouped by level. A year costs ten months. One-time gifts count across all months.
"""

import html
import json
import os
import re
import sys
import unicodedata
import urllib.parse
import urllib.request

START, END = "<!-- supporters:start -->", "<!-- supporters:end -->"
ONE_TIME = "One-time supporters"
# Monthly price each level starts at, highest first. Keep in step with the levels on Buy Me a Coffee.
LEVELS = [("Neo", 15), ("Trinity", 7), ("Morpheus", 3)]
COFFEES = "https://app.buymeacoffee.com/api/creators/slug/byarchitect/coffees"


def read_page(url, *, authenticated=False):
    request = urllib.request.Request(url, headers={"User-Agent": "dejavu-supporters"})
    if authenticated:
        request.add_unredirected_header(
            "Authorization", f"Bearer {os.environ['BMC_TOKEN']}"
        )
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)


def records(endpoint, **params):
    number = 1
    while True:
        url = f"https://developers.buymeacoffee.com/api/v1/{endpoint}?{urllib.parse.urlencode(params)}"
        page = read_page(url, authenticated=True)
        if number == 1 and page.get("error") == f"No {endpoint}":
            return
        if (
            not isinstance(page.get("data"), list)
            or page.get("current_page", number) != number
        ):
            raise ValueError(f"Invalid Buy Me a Coffee {endpoint} page")
        more = bool(page.get("next_page_url"))
        if (more and not page["data"]) or (
            "last_page" in page and more != (number < page["last_page"])
        ):
            raise ValueError(f"Incomplete Buy Me a Coffee {endpoint} page")
        yield from page["data"]
        if not more:
            return
        number += 1
        params["page"] = number


def display_name(value):
    name = " ".join(unicodedata.normalize("NFC", value or "").split())
    if "@" in name or name.casefold() in {"anonymous", "someone"}:
        return ""
    return name


def public_profiles():
    profiles = {}
    number = 1
    while True:
        url = f"{COFFEES}?web=1&page={number}&per_page=10"
        page = read_page(url)
        if page["meta"]["current_page"] != number or not isinstance(page["data"], list):
            raise ValueError("Invalid public Buy Me a Coffee page")
        for item in page["data"]:
            if item.get("support_visibility") not in (1, "1"):
                continue
            if item.get("msg_hidden") not in (0, "0"):
                continue
            name = display_name(item.get("supporter_name"))
            if not name:
                continue
            image = item.get("profile_picture_url") or ""
            if not re.fullmatch(
                r"https://cdn\.buymeacoffee\.com/uploads/profile_pictures/[\w./@-]+",
                image,
            ):
                continue
            for field in ("subscription_id", "support_id"):
                if item.get(field):
                    profiles.setdefault((field, str(item[field])), (name, image))
        if not page["links"]["next"]:
            return profiles
        if not page["data"]:
            raise ValueError("Incomplete public Buy Me a Coffee page")
        number += 1


def level(member):
    monthly = float(member.get("subscription_coffee_price") or 0) * int(
        member.get("subscription_coffee_num") or 1
    )
    if str(member.get("subscription_duration_type", "")).lower().startswith("year"):
        monthly /= 10
    # Prices are whole dollars; the small margin keeps a level when a currency conversion rounds it down by a cent.
    return next((name for name, price in LEVELS if monthly >= price - 0.05), None)


def section(members, payments, profiles):
    groups = {name: [] for name, _ in LEVELS}
    groups[ONE_TIME] = []
    seen = set()

    def add(group, record, name_field, id_field):
        profile = profiles.get((id_field, str(record.get(id_field))))
        if not profile or not display_name(record.get(name_field)):
            return
        name, image = profile
        if name.casefold() in seen:
            return
        groups[group].append(
            f'<p><img src="{image}" alt="Sponsor avatar" width="48" height="48" align="middle">'
            f"&nbsp; <strong>{html.escape(name)}</strong></p>"
        )
        seen.add(name.casefold())

    for member in sorted(members, key=lambda m: m.get("subscription_created_on") or ""):
        # message_visibility 1 means the member made their support public.
        if member.get("message_visibility") not in (1, "1"):
            continue
        where = level(member)
        if where:
            add(where, member, "payer_name", "subscription_id")
    for payment in sorted(payments, key=lambda p: p.get("support_created_on") or ""):
        if payment.get("support_visibility") not in (1, "1"):
            continue
        if payment.get("support_hidden") not in (None, 0, "0"):
            continue
        if payment.get("is_refunded") not in (None, 0, "0") or payment.get(
            "refunded_at"
        ):
            continue
        add(ONE_TIME, payment, "supporter_name", "support_id")

    return "\n".join(row for group in groups.values() for row in group)


def main():
    readme = sys.stdin.read()
    if START not in readme or END not in readme:
        sys.exit("The README has no supporters markers.")
    before, rest = readme.split(START, 1)
    after = rest.split(END, 1)[1]
    rows = section(
        records("subscriptions", status="active"),
        records("supporters", page=1),
        public_profiles(),
    )
    sys.stdout.write(f"{before}{START}\n{rows}\n{END}{after}")


if __name__ == "__main__":
    main()
