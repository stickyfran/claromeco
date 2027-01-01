#!/usr/bin/env python3
"""Scrape public Claro Argentina plans, packs, and prepago promos & validate config/claro-rules.json.

Uses Playwright (Chromium) when available to handle JS-rendered pages, and falls back to
urllib when run with --no-browser or when Playwright is not installed.

Outputs:
  - data/claro_public_catalog.json
  - data/scrape_status.json
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import re
import sys
import urllib.request
from pathlib import Path
from typing import Any

from bs4 import BeautifulSoup

ROOT = Path(__file__).resolve().parent.parent
CONFIG_PATH = ROOT / "config" / "claro-rules.json"
DATA_DIR = ROOT / "data"
CATALOG_OUT = DATA_DIR / "claro_public_catalog.json"
STATUS_OUT = DATA_DIR / "scrape_status.json"

PUBLIC_URLS = {
    "planes": "https://www.claro.com.ar/personas/planes-prepago-pospago",
    "packs": "https://www.claro.com.ar/personas/packs-de-internet",
    "prepago": "https://www.claro.com.ar/personas/elegi-prepago",
    "terminos_prepago": "https://www.claro.com.ar/personas/planes-prepago-pospago/terminos-condiciones-prepago",
}

USER_AGENT = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
)


def validate_rules_config(path: Path) -> dict[str, Any]:
    """Validate config/claro-rules.json structure and regex syntax."""
    errors: list[str] = []
    if not path.exists():
        return {"valid": False, "errors": [f"Missing {path}"]}

    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        return {"valid": False, "errors": [f"Invalid JSON: {exc}"]}

    for key in ("schemaVersion", "mimoVersions", "packCodeNames", "catalog"):
        if key not in data:
            errors.append(f"Missing top-level key: {key}")

    catalog = data.get("catalog", {})
    for key in (
        "homeLinksSelector",
        "gprsAttr",
        "smsAttr",
        "packCardIdPrefix",
        "epicKeywords",
        "roamingKeywords",
        "benefitAltRegex",
    ):
        if key not in catalog:
            errors.append(f"Missing catalog key: {key}")

    regex_str = catalog.get("benefitAltRegex", "")
    if regex_str:
        try:
            re.compile(regex_str, re.IGNORECASE)
        except re.error as exc:
            errors.append(f"Invalid catalog.benefitAltRegex: {exc}")

    return {
        "valid": len(errors) == 0,
        "schemaVersion": data.get("schemaVersion"),
        "errors": errors,
    }


def fetch_html_urllib(url: str, timeout: int = 25) -> str:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language": "es-AR,es;q=0.9",
        },
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        charset = resp.headers.get_content_charset() or "utf-8"
        return resp.read().decode(charset, errors="replace")


def fetch_pages_with_playwright(urls: dict[str, str]) -> dict[str, tuple[str | None, str | None]]:
    from playwright.sync_api import sync_playwright

    results: dict[str, tuple[str | None, str | None]] = {}
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        context = browser.new_context(
            user_agent=USER_AGENT,
            locale="es-AR",
            viewport={"width": 412, "height": 915},
        )
        page = context.new_page()
        for name, url in urls.items():
            try:
                page.goto(url, wait_until="domcontentloaded", timeout=35_000)
                try:
                    page.wait_for_load_state("networkidle", timeout=10_000)
                except Exception:
                    pass
                results[name] = (page.content(), None)
            except Exception as exc:
                results[name] = (None, str(exc))
        browser.close()
    return results


def fetch_pages_without_browser(urls: dict[str, str]) -> dict[str, tuple[str | None, str | None]]:
    results: dict[str, tuple[str | None, str | None]] = {}
    for name, url in urls.items():
        try:
            results[name] = (fetch_html_urllib(url), None)
        except Exception as exc:
            results[name] = (None, str(exc))
    return results


def clean_text(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip()


def extract_cards(html: str, kind: str) -> list[dict[str, Any]]:
    soup = BeautifulSoup(html, "html.parser")
    items: list[dict[str, Any]] = []
    seen: set[str] = set()

    price_re = re.compile(r"\$\s*[\d\.]+(?:,\d+)?")
    data_re = re.compile(r"\b(\d+(?:[.,]\d+)?\s*(?:GB|GIGAS?|MB|MEGAS?))\b", re.IGNORECASE)
    duration_re = re.compile(r"\b(x\s*\d+\s*(?:d[ií]as?|noche|mes(?:es)?|a[nñ]o)|30\s*d[ií]as?|7\s*d[ií]as?|3\s*d[ií]as?|1\s*d[ií]a|1\s*noche)\b", re.IGNORECASE)

    # First check structured JSON-LD / __NEXT_DATA__ if present
    for script in soup.select('script[type="application/ld+json"]'):
        raw = (script.string or "").strip()
        if not raw:
            continue
        try:
            payload = json.loads(raw)
        except Exception:
            continue
        if isinstance(payload, dict) and payload.get("@type") == "Product":
            name = clean_text(str(payload.get("name", "")))
            if name and name not in seen:
                seen.add(name)
                offers = payload.get("offers") or {}
                items.append(
                    {
                        "kind": kind,
                        "title": name,
                        "price": str(offers.get("price", "")) if isinstance(offers, dict) else "",
                        "raw": clean_text(str(payload.get("description", "")))[:240],
                    }
                )

    # Generic resilient card extraction across Claro Contentful/React layouts
    candidates = soup.select("article, [class*='card' i], [class*='plan' i], [class*='pack' i], li")
    for el in candidates:
        text = clean_text(el.get_text(" ", strip=True))
        if len(text) < 25 or len(text) > 700:
            continue
        has_price = bool(price_re.search(text))
        has_data = bool(data_re.search(text))
        has_keyword = any(
            kw in text.lower()
            for kw in ("prepago", "pospago", "giga", "gb", "pack", "recarg", "roaming", "épico", "epico")
        )
        if not ((has_price and (has_data or has_keyword)) or ("épico" in text.lower() and has_keyword)):
            continue

        # Skip huge parent containers if they contain smaller matching cards
        if len(el.select("article, [class*='card' i]")) > 2:
            continue

        title_el = el.select_one("h1, h2, h3, h4, strong")
        title = clean_text(title_el.get_text(" ", strip=True)) if title_el else text[:80]
        dedup_key = f"{title.lower()}|{price_re.findall(text)[:1]}"
        if dedup_key in seen:
            continue
        seen.add(dedup_key)

        prices = price_re.findall(text)
        data_amounts = data_re.findall(text)
        durations = duration_re.findall(text)

        items.append(
            {
                "kind": kind,
                "title": title[:120],
                "data": data_amounts[0] if data_amounts else None,
                "duration": durations[0] if durations else None,
                "price": prices[0] if prices else None,
                "allPrices": prices[:4],
                "isEpic": "épico" in text.lower() or "epico" in text.lower(),
                "hasRoaming": "roaming" in text.lower(),
                "hasWhatsapp": "whatsapp" in text.lower(),
                "summary": text[:300],
            }
        )

    return items


def extract_prepago_tariffs(html: str) -> list[dict[str, str]]:
    soup = BeautifulSoup(html, "html.parser")
    text = clean_text(soup.get_text("\n", strip=True))
    patterns = [
        ("Establecimiento de llamada", r"Establecimiento de llamada:\s*(\$[\d.,]+)"),
        ("Segundo local", r"Segundo local:\s*(\$[\d.,]+)"),
        ("SMS nacional", r"SMS nacional:\s*(\$[\d.,]+)"),
        ("Internet por día", r"Internet por d[ií]a:\s*([^$\n]{0,20}\$[\d.,]+)"),
        ("Pack Conectado", r"Pack Conectado:\s*(\$[\d.,]+)"),
    ]
    tariffs: list[dict[str, str]] = []
    for label, pattern in patterns:
        match = re.search(pattern, text, re.IGNORECASE)
        if match:
            tariffs.append({"label": label, "value": clean_text(match.group(1))})
    return tariffs


def main() -> int:
    parser = argparse.ArgumentParser(description="Scrape public Claro Argentina plans & packs.")
    parser.add_argument("--no-browser", action="store_true", help="Skip Playwright and use urllib.")
    args = parser.parse_args()

    DATA_DIR.mkdir(parents=True, exist_ok=True)
    now_iso = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")

    rules_check = validate_rules_config(CONFIG_PATH)

    used_browser = False
    if args.no_browser:
        pages = fetch_pages_without_browser(PUBLIC_URLS)
    else:
        try:
            pages = fetch_pages_with_playwright(PUBLIC_URLS)
            used_browser = True
        except Exception as exc:
            print(f"[warn] Playwright unavailable ({exc}); falling back to urllib.", file=sys.stderr)
            pages = fetch_pages_without_browser(PUBLIC_URLS)

    page_status: dict[str, Any] = {}
    planes: list[dict[str, Any]] = []
    packs: list[dict[str, Any]] = []
    prepago_promos: list[dict[str, Any]] = []
    tariffs: list[dict[str, str]] = []

    for name, (html, err) in pages.items():
        if err or not html:
            page_status[name] = {"ok": False, "url": PUBLIC_URLS[name], "error": err or "empty response"}
            continue
        page_status[name] = {"ok": True, "url": PUBLIC_URLS[name], "bytes": len(html)}
        if name == "planes":
            planes = extract_cards(html, "plan")
        elif name == "packs":
            packs = extract_cards(html, "pack")
        elif name == "prepago":
            prepago_promos = extract_cards(html, "prepago_promo")
        elif name == "terminos_prepago":
            tariffs = extract_prepago_tariffs(html)

    catalog = {
        "schemaVersion": 1,
        "updatedAt": now_iso,
        "engine": "playwright-chromium" if used_browser else "urllib-bs4",
        "sources": PUBLIC_URLS,
        "counts": {
            "planes": len(planes),
            "packs": len(packs),
            "prepagoPromos": len(prepago_promos),
            "tariffs": len(tariffs),
        },
        "planes": planes,
        "packs": packs,
        "prepagoPromos": prepago_promos,
        "tariffs": tariffs,
    }

    status = {
        "updatedAt": now_iso,
        "engine": catalog["engine"],
        "rulesConfig": rules_check,
        "pages": page_status,
        "counts": catalog["counts"],
    }

    # Preserve previous updatedAt when content is unchanged so daily CI doesn't produce noisy commits
    if CATALOG_OUT.exists():
        try:
            prev = json.loads(CATALOG_OUT.read_text(encoding="utf-8"))
            prev_cmp = {k: v for k, v in prev.items() if k != "updatedAt"}
            curr_cmp = {k: v for k, v in catalog.items() if k != "updatedAt"}
            if prev_cmp == curr_cmp:
                catalog["updatedAt"] = prev.get("updatedAt", now_iso)
                status["updatedAt"] = prev.get("updatedAt", now_iso)
        except Exception:
            pass

    CATALOG_OUT.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    STATUS_OUT.write_text(json.dumps(status, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print(json.dumps(status, ensure_ascii=False, indent=2))
    return 0 if rules_check["valid"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
