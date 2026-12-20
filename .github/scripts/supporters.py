#!/usr/bin/env python3
"""Writes active members and one-time Buy Me a Coffee supporters to Dejavu's README.

Usage: supporters.py < README.md > README.new.md
Reads public names with BMC_TOKEN and replaces the text between the supporters markers.
Memberships are grouped by level. A year costs ten months. One-time gifts count across all months.
"""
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
MAX_NAME = 40


def records(endpoint, **params):
    number = 1
    while True:
        url = f"https://developers.buymeacoffee.com/api/v1/{endpoint}?{urllib.parse.urlencode(params)}"
        request = urllib.request.Request(url, headers={"User-Agent": "dejavu-supporters"})
        request.add_unredirected_header("Authorization", f"Bearer {os.environ['BMC_TOKEN']}")
        with urllib.request.urlopen(request, timeout=20) as response:
            page = json.load(response)
        if number == 1 and page.get("error") == f"No {endpoint}":
            return
        if not isinstance(page.get("data"), list) or page.get("current_page", number) != number:
            raise ValueError(f"Invalid Buy Me a Coffee {endpoint} page")
        more = bool(page.get("next_page_url"))
        if (more and not page["data"]) or ("last_page" in page and more != (number < page["last_page"])):
            raise ValueError(f"Incomplete Buy Me a Coffee {endpoint} page")
        yield from page["data"]
        if not more:
            return
        number += 1
        params["page"] = number


def level(member):
    monthly = float(member.get("subscription_coffee_price") or 0) * int(member.get("subscription_coffee_num") or 1)
    if str(member.get("subscription_duration_type", "")).lower().startswith("year"):
        monthly /= 10
    # Prices are whole dollars; the small margin keeps a level when a currency conversion rounds it down by a cent.
    return next((name for name, price in LEVELS if monthly >= price - 0.05), None)


def clean(name):
    if not name or re.search(r"\S@\S", name):
        return ""
    # Only letters, numbers, spaces and simple punctuation, so a name cannot add links, pictures or markup.
    name = "".join(
        c for c in unicodedata.normalize("NFC", name) if unicodedata.category(c)[0] in "LNZ" or c in ".-'"
    )
    name = re.sub(r"\s+", " ", name).strip()
    return name[: MAX_NAME - 1].rstrip() + "…" if len(name) > MAX_NAME else name


def section(members, payments):
    groups = {name: [] for name, _ in LEVELS}
    groups[ONE_TIME] = []
    seen = set()

    def add(group, display_name):
        name = clean(display_name)
        key = name.casefold()
        if name and key not in seen and key not in {"anonymous", "someone"}:
            groups[group].append(name)
            seen.add(key)

    for member in sorted(members, key=lambda m: m.get("subscription_created_on") or ""):
        # message_visibility 1 means the member made their support public.
        if member.get("message_visibility") not in (1, "1"):
            continue
        where = level(member)
        if where:
            add(where, member.get("payer_name"))
    for payment in sorted(payments, key=lambda p: p.get("support_created_on") or ""):
        if payment.get("support_visibility") not in (1, "1"):
            continue
        if payment.get("support_hidden") not in (None, 0, "0"):
            continue
        if payment.get("is_refunded") not in (None, 0, "0") or payment.get("refunded_at"):
            continue
        add(ONE_TIME, payment.get("supporter_name"))

    lines = [f"**{label}** · " + " · ".join(names) for label, names in groups.items() if names]
    return "\n\n".join(lines) or "No public names to show yet."


def main():
    readme = sys.stdin.read()
    if START not in readme or END not in readme:
        sys.exit("The README has no supporters markers.")
    before, rest = readme.split(START, 1)
    after = rest.split(END, 1)[1]
    names = section(records("subscriptions", status="active"), records("supporters", page=1))
    sys.stdout.write(f"{before}{START}\n{names}\n{END}{after}")


if __name__ == "__main__":
    main()
