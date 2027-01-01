#!/usr/bin/env python3
"""Scrape public Claro Argentina plans, packs, and prepago promos & validate config/claro-rules.json.

Uses Playwright (Chromium) to click segment tabs (Prepago / Pospago) and pagination buttons
on claro.com.ar, and falls back to urllib when run with --no-browser or without Playwright.

Card extraction is anchored on CTA buttons ("Lo quiero") and walks up to the tightest card
container, so it stays resilient even when Claro changes CSS module class names.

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
    "promos_recarga": "https://www.claro.com.ar/asistencia/servicios-en-tu-celu/packs-y-recargas/que-promociones-tengo-cuando-recargo",
}

USER_AGENT = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
)

PRICE_RE = re.compile(r"\$\s*[\d\.]+(?:,\d+)?")
NO_TAX_RE = re.compile(r"Precio sin impuestos?:\s*(\$\s*[\d\.]+(?:,\d+)?)", re.IGNORECASE)
DISCOUNT_RE = re.compile(r"(\d+%\s*(?:de\s*)?(?:descuento|OFF))", re.IGNORECASE)
BEFORE_PRICE_RE = re.compile(r"Antes:\s*(\$\s*[\d\.]+(?:,\d+)?)", re.IGNORECASE)
DATA_RE = re.compile(r"\b(\d+(?:[.,]\d+)?\s*(?:GB|GIGAS?|MB|MEGAS?))\b", re.IGNORECASE)
DURATION_RE = re.compile(
    r"\b(x\s*\d+\s*(?:d[ií]as?|noches?|mes(?:es)?|a[nñ]os?)|\d+\s*d[ií]as?|por\s*mes|mensual)\b",
    re.IGNORECASE,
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

    for idx, entry in enumerate(data.get("appIconPatterns", [])):
        if not isinstance(entry, dict) or not entry.get("name") or not entry.get("regex"):
            errors.append(f"Invalid appIconPatterns[{idx}] entry")
            continue
        try:
            re.compile(entry["regex"], re.IGNORECASE)
        except re.error as exc:
            errors.append(f"Invalid appIconPatterns[{idx}].regex: {exc}")

    return {
        "valid": len(errors) == 0,
        "schemaVersion": data.get("schemaVersion"),
        "errors": errors,
    }


DEFAULT_APP_ICON_PATTERNS = [
    ("WhatsApp", re.compile(r"whatsapp|\bwsp\b|\bwa\b", re.IGNORECASE)),
    ("Instagram", re.compile(r"instagram|\big\b", re.IGNORECASE)),
    ("TikTok", re.compile(r"tik\s*tok", re.IGNORECASE)),
    ("Facebook", re.compile(r"facebook|\bfb\b", re.IGNORECASE)),
    ("X / Twitter", re.compile(r"twitter|icono[\s_-]*x\b|\blogo[\s_-]*x\b", re.IGNORECASE)),
    ("Spotify", re.compile(r"spotify", re.IGNORECASE)),
    ("YouTube", re.compile(r"youtube", re.IGNORECASE)),
    ("Prime Video", re.compile(r"prime\s*video", re.IGNORECASE)),
    ("Disney+", re.compile(r"disney", re.IGNORECASE)),
    ("Claro Video", re.compile(r"claro\s*video", re.IGNORECASE)),
    ("Claro Música", re.compile(r"claro\s*m[uú]sica", re.IGNORECASE)),
    ("Free Fire", re.compile(r"free[\s_-]*fire", re.IGNORECASE)),
    ("Redes sociales", re.compile(r"redes\s*sociales|\brrss\b", re.IGNORECASE)),
    ("Roaming", re.compile(r"roaming|planeta", re.IGNORECASE)),
    ("Noches Libres", re.compile(r"noches?\s*libres?", re.IGNORECASE)),
]


def load_app_icon_patterns(path: Path) -> list[tuple[str, re.Pattern[str]]]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        entries = data.get("appIconPatterns")
        if not isinstance(entries, list) or not entries:
            return DEFAULT_APP_ICON_PATTERNS
        loaded: list[tuple[str, re.Pattern[str]]] = []
        for entry in entries:
            name = str(entry.get("name", "")).strip()
            regex_str = str(entry.get("regex", "")).strip()
            if name and regex_str:
                loaded.append((name, re.compile(regex_str, re.IGNORECASE)))
        return loaded or DEFAULT_APP_ICON_PATTERNS
    except Exception:
        return DEFAULT_APP_ICON_PATTERNS


APP_ICON_PATTERNS = load_app_icon_patterns(CONFIG_PATH)

EXTRA_DATA_RE = re.compile(
    r"(\+?\s*\d+(?:[.,]\d+)?\s*(?:GB|GIGAS?|MB|MEGAS?)\s*(?:para|de|exclusiv\w*|extra\w*|gratis|en)\s*[A-Za-zÁÉÍÓÚáéíóúñÑ0-9 ,+/]+)",
    re.IGNORECASE,
)

PURE_PRICE_NUM_RE = re.compile(r"^\$?\s*[\d\.]+(?:,\d+)?$")


def clean_text(text: str) -> str:
    return re.sub(r"\s+", " ", text.replace("\u200b", "").replace("\xa0", " ")).strip()


def extract_lines(el: Any) -> list[str]:
    lines: list[str] = []
    skip_exact = {
        "lo quiero",
        "ver más",
        "ver mas",
        "ver más arrow icon",
        "incluye:",
        "incluye",
        "tenés:",
        "tenes:",
        "/mes",
        "mes",
        "pospago",
        "prepago",
        "términos y condiciones",
        "terminos y condiciones",
    }
    for raw in el.get_text("\n", strip=True).splitlines():
        line = clean_text(raw)
        if not line:
            continue
        if line.lower() in skip_exact:
            continue
        if line not in lines:
            lines.append(line)
    return lines


def extract_icon_metadata(card: Any) -> tuple[list[str], list[str], list[str]]:
    """Return (detected_apps, raw_image_alts, extra_data_from_attrs) from images/SVGs inside a card."""
    detected_apps: list[str] = []
    raw_alts: list[str] = []
    extra_data: list[str] = []

    for el in card.select("img, svg, [aria-label]"):
        candidates = [
            clean_text(str(el.get("alt") or "")),
            clean_text(str(el.get("title") or "")),
            clean_text(str(el.get("aria-label") or "")),
        ]
        # For <img> tags, also inspect the filename (ignoring query strings) for clues like "tiktok.svg"
        src = str(el.get("src") or "").split("?")[0]
        filename = src.rsplit("/", 1)[-1] if src else ""

        title_tag = el.find("title") if getattr(el, "name", None) == "svg" else None
        if title_tag:
            candidates.append(clean_text(title_tag.get_text(" ", strip=True)))

        for label in candidates:
            if not label:
                continue
            if label not in raw_alts and len(label) <= 100:
                raw_alts.append(label)
            for match in EXTRA_DATA_RE.findall(label):
                cleaned_m = clean_text(match)
                if cleaned_m and cleaned_m not in extra_data:
                    extra_data.append(cleaned_m)

        blob = " ".join(c for c in candidates if c) + (" " + filename if filename else "")
        if not blob.strip():
            continue
        for app_name, pattern in APP_ICON_PATTERNS:
            if pattern.search(blob) and app_name not in detected_apps:
                detected_apps.append(app_name)

    return detected_apps, raw_alts[:12], extra_data[:6]


def count_cta_matches(el: Any) -> int:
    text = clean_text(el.get_text(" ", strip=True)).lower()
    return text.count("lo quiero")


def extract_cards_from_html(html: str, kind: str, segment: str) -> list[dict[str, Any]]:
    soup = BeautifulSoup(html, "html.parser")
    items: list[dict[str, Any]] = []
    seen: set[str] = set()

    # Anchor on every "Lo quiero" CTA element and walk up to the tightest single-card container.
    cta_nodes = [
        el
        for el in soup.find_all(["a", "button", "span", "div"])
        if clean_text(el.get_text(" ", strip=True)).lower() == "lo quiero"
        and not el.find(["a", "button"], string=re.compile(r"lo\s+quiero", re.IGNORECASE))
    ]

    for cta in cta_nodes:
        card = None
        parent = cta.parent
        for _ in range(10):
            if parent is None or parent.name in {"body", "html"}:
                break
            if count_cta_matches(parent) > 1:
                break
            text = clean_text(parent.get_text(" ", strip=True))
            has_price = bool(PRICE_RE.search(text))
            has_detail = bool(DATA_RE.search(text) or DURATION_RE.search(text) or NO_TAX_RE.search(text))
            if has_price and has_detail and len(text) <= 950:
                card = parent
                # Keep climbing only one level further if parent still has 1 CTA and captures the card header/badge.
                grand = parent.parent
                if (
                    grand is not None
                    and grand.name not in {"body", "html", "main"}
                    and count_cta_matches(grand) == 1
                    and len(clean_text(grand.get_text(" ", strip=True))) <= 950
                ):
                    parent = grand
                    continue
                break
            parent = parent.parent

        if card is None:
            continue

        full_text = clean_text(card.get_text(" ", strip=True))
        lower = full_text.lower()
        # Filter out non-plan hero banners that only say "Recargá $2000 Lo quiero"
        if len(full_text) < 35:
            continue

        lines = extract_lines(card)
        prices = PRICE_RE.findall(full_text)
        no_tax_match = NO_TAX_RE.search(full_text)
        discount_match = DISCOUNT_RE.search(full_text)
        before_match = BEFORE_PRICE_RE.search(full_text)
        data_amounts = DATA_RE.findall(full_text)
        durations = DURATION_RE.findall(full_text)

        # Pick a meaningful title (avoid noise lines like "POSPAGO", "PREPAGO", "negro", prices)
        title_parts: list[str] = []
        for line in lines:
            ll = line.lower()
            if ll in {"pospago", "prepago", "whatsapp negro", "rrss negro", "icon smartphone color gris", "icono smartphone hombre gris", "icono planeta flecha global"}:
                continue
            if line.startswith("$") or ll.startswith("precio sin impuesto") or ll.startswith("antes:"):
                continue
            if discount_match and line == discount_match.group(1):
                continue
            title_parts.append(line)
            if len(title_parts) == 2:
                break
        title = " • ".join(title_parts) if title_parts else full_text[:90]

        # Build clean benefits list skipping header/price/icon alt noise
        benefits = [
            line
            for line in lines
            if not line.startswith("$")
            and not PURE_PRICE_NUM_RE.match(line)
            and not line.lower().startswith("precio sin impuesto")
            and not line.lower().startswith("antes:")
            and not (discount_match and line == discount_match.group(1))
            and "icono" not in line.lower()
            and "icon " not in line.lower()
            and "negro" not in line.lower()
            and line.lower() not in {"pospago", "prepago", "incluye", "incluye:"}
            and line not in title_parts
            and len(line) <= 100
        ]

        # Extract app logos / icons & extra-GB notes from <img>, <svg>, aria-label, title
        icon_apps, image_alts, attr_extra_data = extract_icon_metadata(card)
        text_extra_data = [
            clean_text(m)
            for m in EXTRA_DATA_RE.findall(full_text)
            if clean_text(m)
        ]
        extra_data = list(dict.fromkeys(attr_extra_data + text_extra_data))[:6]

        # Also detect apps mentioned directly in card text so icon_apps is complete
        for app_name, pattern in APP_ICON_PATTERNS:
            if pattern.search(full_text) and app_name not in icon_apps:
                icon_apps.append(app_name)

        # Detect explicit segment from badge inside card if present
        detected_segment = segment
        if re.search(r"\bpospago\b", lower) and not re.search(r"\bprepago\b", lower):
            detected_segment = "pospago"
        elif re.search(r"\bprepago\b", lower) and not re.search(r"\bpospago\b", lower):
            detected_segment = "prepago"

        dedup_key = f"{detected_segment}|{title.lower()}|{prices[0] if prices else ''}|{durations[0].lower() if durations else ''}"
        if dedup_key in seen:
            continue
        seen.add(dedup_key)

        items.append(
            {
                "kind": kind,
                "segment": detected_segment,
                "title": title[:140],
                "data": data_amounts[0] if data_amounts else None,
                "duration": durations[0] if durations else None,
                "price": prices[0] if prices else None,
                "priceWithoutTax": no_tax_match.group(1) if no_tax_match else None,
                "originalPrice": before_match.group(1) if before_match else None,
                "discount": discount_match.group(1) if discount_match else None,
                "benefits": benefits[:12],
                "apps": icon_apps,
                "extraData": extra_data,
                "imageAlts": image_alts,
                "isEpic": "épico" in lower or "epico" in lower,
                "hasRoaming": "roaming" in lower,
                "hasWhatsapp": "whatsapp" in lower or "WhatsApp" in icon_apps,
                "summary": full_text[:320],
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


def _parse_ars_amount(raw: str) -> int | None:
    digits = re.sub(r"[^\d]", "", raw)
    return int(digits) if digits else None


def extract_recharge_promos(html: str) -> list[dict[str, Any]]:
    """Extract official prepago recharge promo tiers from asistencia.claro.com.ar."""
    soup = BeautifulSoup(html, "html.parser")
    text = clean_text(soup.get_text(" ", strip=True))
    tiers: list[dict[str, Any]] = []

    # Match ranged tiers: "$2.000 a $2.500: ..."
    range_re = re.compile(
        r"\$\s*([\d\.]+)\s*a\s*\$\s*([\d\.]+)\s*:\s*([^$]+?)(?=\s*(?:\$\s*[\d\.]+|Desde\s+\$|Conoc[eé]\s+m[aá]s|Recarg[aá]\s+ahora|\¿Te\s+result))",
        re.IGNORECASE,
    )
    for m in range_re.finditer(text):
        min_amt = _parse_ars_amount(m.group(1))
        max_amt = _parse_ars_amount(m.group(2))
        desc = clean_text(m.group(3)).rstrip(".")
        if min_amt is None or not desc:
            continue
        has_data = bool(re.search(r"\b\d+\s*(?:GB|MB|gigas?|megas?)\b", desc, re.IGNORECASE))
        tiers.append(
            {
                "minAmount": min_amt,
                "maxAmount": max_amt,
                "label": f"${m.group(1)} a ${m.group(2)}",
                "benefits": desc,
                "hasBonusData": has_data,
                "badge": "GIGAS DE REGALO" if has_data else "PROMO",
            }
        )

    # Match open-ended top tier: "Desde $9.000 x 30 días: ..."
    desde_re = re.compile(
        r"Desde\s+\$\s*([\d\.]+)(?:\s+x\s+(\d+\s*d[ií]as?))?\s*:\s*(.+?)(?=\s*(?:Conoc[eé]\s+m[aá]s|Recarg[aá]\s+ahora|\¿Te\s+result))",
        re.IGNORECASE,
    )
    for m in desde_re.finditer(text):
        min_amt = _parse_ars_amount(m.group(1))
        duration = clean_text(m.group(2)) if m.group(2) else None
        desc = clean_text(m.group(3)).rstrip(".")
        if min_amt is None or not desc:
            continue
        has_data = bool(re.search(r"\b\d+\s*(?:GB|MB|gigas?|megas?)\b", desc, re.IGNORECASE))
        tiers.append(
            {
                "minAmount": min_amt,
                "maxAmount": None,
                "duration": f"x {duration}" if duration else None,
                "label": f"Desde ${m.group(1)}",
                "benefits": desc,
                "hasBonusData": has_data,
                "badge": "GIGAS DE REGALO" if has_data else "PROMO",
            }
        )

    tiers.sort(key=lambda t: t["minAmount"])
    return tiers


def merge_unique(target: list[dict[str, Any]], incoming: list[dict[str, Any]], seen: set[str]) -> int:
    added = 0
    for item in incoming:
        key = f"{item['segment']}|{item['title'].lower()}|{item.get('price')}|{item.get('duration')}"
        if key not in seen:
            seen.add(key)
            target.append(item)
            added += 1
    return added


def click_tab_by_text(page: Any, labels: list[str]) -> bool:
    for label in labels:
        try:
            locator = page.locator("button, [role='tab'], a").filter(
                has_text=re.compile(rf"^\s*{re.escape(label)}\s*$", re.IGNORECASE)
            )
            if locator.count() > 0:
                locator.first.click(timeout=5_000)
                page.wait_for_timeout(1_200)
                return True
        except Exception:
            continue
    return False


def scrape_paginated(page: Any, kind: str, segment: str, seen: set[str], out: list[dict[str, Any]]) -> int:
    added = merge_unique(out, extract_cards_from_html(page.content(), kind, segment), seen)
    for page_num in ("2", "3", "4"):
        try:
            btn = page.locator("button, [role='button'], a").filter(
                has_text=re.compile(rf"^\s*{page_num}\s*$")
            )
            if btn.count() == 0:
                break
            if not btn.first.is_visible():
                break
            btn.first.click(timeout=4_000)
            page.wait_for_timeout(1_000)
            added += merge_unique(out, extract_cards_from_html(page.content(), kind, segment), seen)
        except Exception:
            break
    return added


def scrape_with_playwright() -> dict[str, Any]:
    from playwright.sync_api import sync_playwright

    planes: list[dict[str, Any]] = []
    packs: list[dict[str, Any]] = []
    prepago_promos: list[dict[str, Any]] = []
    tariffs: list[dict[str, str]] = []
    page_status: dict[str, Any] = {}
    seen_planes: set[str] = set()
    seen_packs: set[str] = set()

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        context = browser.new_context(
            user_agent=USER_AGENT,
            locale="es-AR",
            viewport={"width": 412, "height": 915},
        )
        page = context.new_page()

        # 1. Planes Prepago & Pospago
        try:
            page.goto(PUBLIC_URLS["planes"], wait_until="domcontentloaded", timeout=35_000)
            try:
                page.wait_for_load_state("networkidle", timeout=10_000)
            except Exception:
                pass
            page.wait_for_timeout(1_500)
            html_default = page.content()
            c_default = merge_unique(planes, extract_cards_from_html(html_default, "plan", "prepago"), seen_planes)
            c_pos = 0
            if click_tab_by_text(page, ["Pospago", "Para Pospago"]):
                c_pos = merge_unique(planes, extract_cards_from_html(page.content(), "plan", "pospago"), seen_planes)
            c_pre = 0
            if click_tab_by_text(page, ["Prepago", "Para Prepago"]):
                c_pre = merge_unique(planes, extract_cards_from_html(page.content(), "plan", "prepago"), seen_planes)
            page_status["planes"] = {
                "ok": True,
                "url": PUBLIC_URLS["planes"],
                "bytes": len(html_default),
                "added": {"default": c_default, "pospago": c_pos, "prepago": c_pre},
            }
        except Exception as exc:
            page_status["planes"] = {"ok": False, "url": PUBLIC_URLS["planes"], "error": str(exc)}

        # 2. Packs de Internet (Para Pospago + Para Prepago + pagination)
        try:
            page.goto(PUBLIC_URLS["packs"], wait_until="domcontentloaded", timeout=35_000)
            try:
                page.wait_for_load_state("networkidle", timeout=10_000)
            except Exception:
                pass
            page.wait_for_timeout(1_500)
            html_packs = page.content()
            c_pos_packs = scrape_paginated(page, "pack", "pospago", seen_packs, packs)
            c_pre_packs = 0
            if click_tab_by_text(page, ["Para Prepago", "Prepago"]):
                c_pre_packs = scrape_paginated(page, "pack", "prepago", seen_packs, packs)
            page_status["packs"] = {
                "ok": True,
                "url": PUBLIC_URLS["packs"],
                "bytes": len(html_packs),
                "added": {"pospago": c_pos_packs, "prepago": c_pre_packs},
            }
        except Exception as exc:
            page_status["packs"] = {"ok": False, "url": PUBLIC_URLS["packs"], "error": str(exc)}

        # 3. Elegí Prepago promos
        try:
            page.goto(PUBLIC_URLS["prepago"], wait_until="domcontentloaded", timeout=35_000)
            try:
                page.wait_for_load_state("networkidle", timeout=10_000)
            except Exception:
                pass
            page.wait_for_timeout(1_000)
            html_prepago = page.content()
            prepago_promos = extract_cards_from_html(html_prepago, "prepago_promo", "prepago")
            page_status["prepago"] = {"ok": True, "url": PUBLIC_URLS["prepago"], "bytes": len(html_prepago)}
        except Exception as exc:
            page_status["prepago"] = {"ok": False, "url": PUBLIC_URLS["prepago"], "error": str(exc)}

        # 4. Términos y precios Prepago
        try:
            page.goto(PUBLIC_URLS["terminos_prepago"], wait_until="domcontentloaded", timeout=35_000)
            try:
                page.wait_for_load_state("networkidle", timeout=8_000)
            except Exception:
                pass
            html_terms = page.content()
            tariffs = extract_prepago_tariffs(html_terms)
            page_status["terminos_prepago"] = {
                "ok": True,
                "url": PUBLIC_URLS["terminos_prepago"],
                "bytes": len(html_terms),
            }
        except Exception as exc:
            page_status["terminos_prepago"] = {
                "ok": False,
                "url": PUBLIC_URLS["terminos_prepago"],
                "error": str(exc),
            }

        # 5. Promociones oficiales de recarga Prepago
        try:
            page.goto(PUBLIC_URLS["promos_recarga"], wait_until="domcontentloaded", timeout=35_000)
            try:
                page.wait_for_load_state("networkidle", timeout=8_000)
            except Exception:
                pass
            html_promos = page.content()
            recharge_promos = extract_recharge_promos(html_promos)
            page_status["promos_recarga"] = {
                "ok": True,
                "url": PUBLIC_URLS["promos_recarga"],
                "bytes": len(html_promos),
            }
        except Exception as exc:
            recharge_promos = []
            page_status["promos_recarga"] = {
                "ok": False,
                "url": PUBLIC_URLS["promos_recarga"],
                "error": str(exc),
            }

        browser.close()

    return {
        "engine": "playwright-chromium",
        "pages": page_status,
        "planes": planes,
        "packs": packs,
        "prepagoPromos": prepago_promos,
        "tariffs": tariffs,
        "rechargePromos": recharge_promos,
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


def scrape_without_browser() -> dict[str, Any]:
    page_status: dict[str, Any] = {}
    planes: list[dict[str, Any]] = []
    packs: list[dict[str, Any]] = []
    prepago_promos: list[dict[str, Any]] = []
    tariffs: list[dict[str, str]] = []
    recharge_promos: list[dict[str, Any]] = []

    for name, url in PUBLIC_URLS.items():
        try:
            html = fetch_html_urllib(url)
            page_status[name] = {"ok": True, "url": url, "bytes": len(html)}
            if name == "planes":
                planes = extract_cards_from_html(html, "plan", "prepago")
            elif name == "packs":
                packs = extract_cards_from_html(html, "pack", "pospago")
            elif name == "prepago":
                prepago_promos = extract_cards_from_html(html, "prepago_promo", "prepago")
            elif name == "terminos_prepago":
                tariffs = extract_prepago_tariffs(html)
            elif name == "promos_recarga":
                recharge_promos = extract_recharge_promos(html)
        except Exception as exc:
            page_status[name] = {"ok": False, "url": url, "error": str(exc)}

    return {
        "engine": "urllib-bs4",
        "pages": page_status,
        "planes": planes,
        "packs": packs,
        "prepagoPromos": prepago_promos,
        "tariffs": tariffs,
        "rechargePromos": recharge_promos,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Scrape public Claro Argentina plans & packs.")
    parser.add_argument("--no-browser", action="store_true", help="Skip Playwright and use urllib.")
    args = parser.parse_args()

    DATA_DIR.mkdir(parents=True, exist_ok=True)
    now_iso = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    rules_check = validate_rules_config(CONFIG_PATH)

    if args.no_browser:
        scraped = scrape_without_browser()
    else:
        try:
            scraped = scrape_with_playwright()
        except Exception as exc:
            print(f"[warn] Playwright unavailable ({exc}); falling back to urllib.", file=sys.stderr)
            scraped = scrape_without_browser()

    catalog = {
        "schemaVersion": 3,
        "updatedAt": now_iso,
        "engine": scraped["engine"],
        "sources": PUBLIC_URLS,
        "counts": {
            "planes": len(scraped["planes"]),
            "packs": len(scraped["packs"]),
            "prepagoPromos": len(scraped["prepagoPromos"]),
            "tariffs": len(scraped["tariffs"]),
            "rechargePromos": len(scraped["rechargePromos"]),
        },
        "planes": scraped["planes"],
        "packs": scraped["packs"],
        "prepagoPromos": scraped["prepagoPromos"],
        "tariffs": scraped["tariffs"],
        "rechargePromos": scraped["rechargePromos"],
    }

    status = {
        "updatedAt": now_iso,
        "engine": scraped["engine"],
        "rulesConfig": rules_check,
        "pages": scraped["pages"],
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

    critical_empty = (
        scraped["engine"] == "playwright-chromium"
        and (catalog["counts"]["planes"] == 0 or catalog["counts"]["packs"] == 0)
    )
    status["alert"] = critical_empty

    CATALOG_OUT.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    STATUS_OUT.write_text(json.dumps(status, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print(json.dumps(status, ensure_ascii=False, indent=2))
    if not rules_check["valid"]:
        return 1
    if critical_empty:
        print("[alert] Critical scrape count dropped to 0 (planes or packs).", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
