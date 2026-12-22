#!/usr/bin/env python3
"""
Before/after safety net for refactoring: records what the app shows for a fixed set of requests, so a change that
should not alter results can be checked against real data.

    python tools/snapshot.py take    before/   [--api http://localhost:8080] [--db data/vault.db]
    ... change code, rebuild, restart the backend ...
    python tools/snapshot.py take    after/
    python tools/snapshot.py compare before/ after/ [--ignore linkCertain,otherField]

`take` saves one JSON file per section (search results, card pages, collection, movers, card data, and with --db
the derived product table). `compare` lists every section that differs and the first differences in it.
Only the standard library is used. Nothing is written to the app.
"""
import json
import pathlib
import random
import sqlite3
import sys
import urllib.parse
import urllib.request

QUERIES = ["", "bolt", "doom", "swamp", "sol ring", "persecutor", "ranger-captain", "crusade", "token",
           "t:goblin c:r", "otag:removal", "f:modern mv<=2", "is:ownedcard", "earth's mightiest"]
SORTS = ["NAME", "PRICE_DESC", "PRICE_ASC", "NEWEST", "SET"]
# every filter is part of the query language; each is added to each query
FILTERS = ["", "is:owned", "!is:owned p:10-", "r:mythic s:ltc", "y:1993-1996", "p:-0.5"]
PRODUCT_COLUMNS = ["id_product", "name", "set_name", "set_code", "collector_number", "rarity", "released_at",
                   "oracle_id", "scryfall_id", "image_normal", "image_art_crop", "is_mtg", "hidden", "id_expansion",
                   "link_method", "link_note", "link_certain", "finishes", "foil_only", "printing_id", "finish"]


def get(api, path, **params):
    url = api + path + ("?" + urllib.parse.urlencode(params) if params else "")
    with urllib.request.urlopen(url, timeout=300) as r:
        return json.load(r)


def take(out, api, db):
    out.mkdir(parents=True, exist_ok=True)
    sections = {}
    search = {}
    for q in QUERIES:
        for sort in SORTS:
            for unique in ("true", "false"):
                for i, f in enumerate(FILTERS):
                    key = f"q={q}|sort={sort}|unique={unique}|filter={i}"
                    found = get(api, "/api/cards/search", q=f"{q} {f}".strip(), sort=sort, unique=unique, limit=100)
                    # {cards, count} since 21 Dec 2026, a bare list before
                    search[key] = found if isinstance(found, dict) else {"cards": found, "count": get(
                        api, "/api/cards/search/count", q=f"{q} {f}".strip(), unique=unique)["count"]}
    sections["search"] = search

    collection = get(api, "/api/collection")
    sections["collection"] = collection
    sections["collection-summary"] = get(api, "/api/collection/summary")
    sections["collection-value"] = get(api, "/api/collection/value-history")
    sections["movers"] = {f"foil={foil}|min={m}": get(api, "/api/market/movers", foil=foil, minCents=m)
                          for foil in ("false", "true") for m in (100, 2000)}
    overview = get(api, "/api/card-data")
    sections["card-data"] = overview
    sections["card-data-owned"] = get(api, "/api/card-data/products")

    # Card pages: everything you own plus a fixed sample of the catalog (same sample every run)
    owned = sorted({e["card"]["idProduct"] for e in collection if e.get("card")} if isinstance(collection, list) else set())
    sample = set(owned)
    if db:
        with sqlite3.connect(db) as c:
            ids = [r[0] for r in c.execute("SELECT id_product FROM cm_product ORDER BY id_product")]
        sample |= set(random.Random(42).sample(ids, min(400, len(ids))))
        for pid in (735313, 735332, 566519, 567741, 716208, 718045):  # known tricky ones
            sample.add(pid)
    cards = {}
    for pid in sorted(sample):
        try:
            cards[str(pid)] = get(api, f"/api/cards/{pid}")
        except urllib.error.HTTPError as e:
            cards[str(pid)] = {"http": e.code}
    sections["cards"] = cards
    sections["history"] = {str(pid): get(api, f"/api/cards/{pid}/history", days=0)
                           for pid in sorted(sample)[:40] if "http" not in cards[str(pid)]}

    if db:
        with sqlite3.connect(db) as c:
            have = {r[1] for r in c.execute("PRAGMA table_info(product)")}
            cols = [col for col in PRODUCT_COLUMNS if col in have]
            rows = c.execute(f"SELECT {', '.join(cols)} FROM product ORDER BY id_product").fetchall()
        sections["product-table"] = {str(r[0]): dict(zip(cols, r)) for r in rows}

    for name, data in sections.items():
        (out / f"{name}.json").write_text(json.dumps(data, sort_keys=True, indent=1, ensure_ascii=False), "utf-8")
    print(f"saved {len(sections)} sections to {out}")


def diff(a, b, path="", found=None, limit=8):
    found = [] if found is None else found
    if len(found) >= limit:
        return found
    if isinstance(a, dict) and isinstance(b, dict):
        for k in sorted(set(a) | set(b)):
            if k not in a or k not in b:
                found.append(f"{path}/{k}: {'only after' if k not in a else 'only before'}")
            else:
                diff(a[k], b[k], f"{path}/{k}", found, limit)
    elif isinstance(a, list) and isinstance(b, list):
        if len(a) != len(b):
            found.append(f"{path}: {len(a)} items before, {len(b)} after")
        for i, (x, y) in enumerate(zip(a, b)):
            diff(x, y, f"{path}[{i}]", found, limit)
    elif a != b:
        found.append(f"{path}: {a!r} -> {b!r}")
    return found


def strip(data, keys):
    """Drops fields a change added on purpose, so the rest can still be compared."""
    if isinstance(data, dict):
        return {k: strip(v, keys) for k, v in data.items() if k not in keys}
    if isinstance(data, list):
        return [strip(v, keys) for v in data]
    return data


def compare(before, after, ignore=()):
    same = True
    for f in sorted({p.name for p in before.glob("*.json")} | {p.name for p in after.glob("*.json")}):
        if not (before / f).exists() or not (after / f).exists():
            print(f"{f}: only in {'after' if not (before / f).exists() else 'before'}")
            same = False
            continue
        a, b = (strip(json.loads((d / f).read_text("utf-8")), set(ignore)) for d in (before, after))
        if a == b:
            print(f"{f}: same")
            continue
        same = False
        print(f"{f}: DIFFERENT")
        for line in diff(a, b):
            print("   ", line)
    sys.exit(0 if same else 1)


if __name__ == "__main__":
    args = sys.argv[1:]
    opt = lambda name, default: args[args.index(name) + 1] if name in args else default
    if len(args) >= 2 and args[0] == "take":
        take(pathlib.Path(args[1]), opt("--api", "http://localhost:8080").rstrip("/"), opt("--db", None))
    elif len(args) >= 3 and args[0] == "compare":
        compare(pathlib.Path(args[1]), pathlib.Path(args[2]), [k for k in opt("--ignore", "").split(",") if k])
    else:
        print(__doc__)
        sys.exit(2)
