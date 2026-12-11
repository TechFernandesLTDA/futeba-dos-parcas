#!/usr/bin/env python3
"""
Multi-source non-destructive enrichment engine (R11) for Futeba dos Parcas venues.

Crosses 5 independent data sources:
  1. Curated city/region datasets (scripts/data/venues-*.json) + CURATED + Maps R9 evidence
  2. OpenStreetMap local candidates (scripts/data/osm-candidates/*.json) + Overpass tags + Nominatim
  3. BrasilAPI CEP v2 + ViaCEP (CEP lookup, street->CEP search, UF->time_zone, reverse geocode)
  4. Official website HTML/JSON-LD parser (hours, WhatsApp, Instagram, phone, amenities,
     surface, rain policy with literal evidence_quote, verified og:image / venue photos)
  5. Futeba internal telemetry (/tmp/futeba-telemetry-snapshot.json: games, GPS reliability, reviews)

Reconciles strictly non-destructively:
  - Preserves `locked == true`, `locked_fields`, `field_locks`, and non-empty owner fields
    (except exact importer default 08:00-23:59 hours when better hours exist, legacy dict
    `photo_url`/`photos` normalization to verified string URLs, and low-precision R10
    city/CEP centroid coordinates when higher-precision street/venue coords succeed).
  - Never fabricates coordinates, CEPs, phones, prices, outdoor rain policies, or photos.
  - Verifies candidate photos via HTTP 200 + `image/*` + binary dimension/non-logo checks.
  - Emits safe semantic-duplicate proposals (`games_count == 0` verified).
"""

from __future__ import annotations

import argparse
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
import glob
import html as html_lib
from html.parser import HTMLParser
import json
import math
import os
import re
import struct
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

USER_AGENT = "FutebaDosParcasEnricher/2.0 (+https://futebadosparcas.com.br)"

BR_LAT_MIN, BR_LAT_MAX = -34.0, 5.4
BR_LON_MIN, BR_LON_MAX = -74.0, -32.0

UF_TO_TIMEZONE = {
    "SP": "America/Sao_Paulo",
    "PR": "America/Sao_Paulo",
    "SC": "America/Sao_Paulo",
    "RS": "America/Sao_Paulo",
    "MG": "America/Sao_Paulo",
    "RJ": "America/Sao_Paulo",
    "ES": "America/Sao_Paulo",
    "BA": "America/Sao_Paulo",
    "PE": "America/Sao_Paulo",
    "PB": "America/Sao_Paulo",
    "CE": "America/Sao_Paulo",
    "RN": "America/Sao_Paulo",
    "AL": "America/Sao_Paulo",
    "SE": "America/Sao_Paulo",
    "PI": "America/Sao_Paulo",
    "GO": "America/Sao_Paulo",
    "DF": "America/Sao_Paulo",
    "TO": "America/Sao_Paulo",
    "MS": "America/Cuiaba",
    "MT": "America/Cuiaba",
    "AM": "America/Manaus",
    "RO": "America/Manaus",
    "RR": "America/Manaus",
    "PA": "America/Belem",
    "AP": "America/Belem",
    "MA": "America/Belem",
    "AC": "America/Rio_Branco",
}

NAME_STOPWORDS = {
    "quadra", "quadras", "campo", "campos", "arena", "arenas", "society", "futsal",
    "esporte", "esportes", "esportiva", "esportivo", "clube", "club", "centro",
    "complexo", "poliesportivo", "gremio", "associacao", "soccer", "futebol",
    "do", "da", "de", "dos", "das", "no", "na", "em", "e", "o", "a", "locacao",
    "aluguel", "fut7", "fut5",
}

WEEKDAY_KEYS = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"]

CITY_CENTROID_ADDRESSTYPES = {
    "city", "town", "village", "municipality", "administrative",
    "county", "state", "country", "region",
}

EXACT_COORD_ADDRESSTYPES = {
    "house", "building", "leisure", "sport", "pitch", "sports_centre",
    "stadium", "club", "amenity", "commercial", "retail", "industrial",
    "tourism", "office", "shop",
}

STREET_COORD_ADDRESSTYPES = {
    "road", "highway", "residential", "tertiary", "secondary", "primary",
    "trunk", "unclassified", "postcode", "suburb", "neighbourhood", "quarter",
    "pedestrian", "service",
}

SURFACE_PT_LABELS = {
    "synthetic_grass": "grama sintética",
    "natural_grass": "grama natural",
    "wood": "piso de madeira",
    "sand": "areia",
    "concrete": "cimento",
    "multisport": "piso poliesportivo",
}

AMENITY_PT_LABELS = {
    "parking": "estacionamento",
    "shower": "duchas",
    "locker_room": "vestiários",
    "bbq": "churrasqueira",
    "bar": "lanchonete/bar",
    "lighting": "iluminação",
    "wifi": "Wi-Fi",
    "bleachers": "arquibancada",
    "kids_area": "espaço kids",
}

MODALITY_PT_LABELS = {
    "SOCIETY": "society",
    "FUTSAL": "futsal",
    "CAMPO": "futebol de campo",
    "AREIA": "futebol de areia",
    "OUTROS": "futebol",
}

BAD_IMAGE_URL_TOKENS = (
    "favicon", ".ico", ".svg", "logo", "lgo", "sprite", "avatar", "placeholder",
    "default-image", "no-image", "blank", "1x1", "pixel", "spinner", "loading",
    "maps.gstatic", "streetview", "gravatar", "wp-emoji", "emoji", "badge",
    "whatsapp-icon", "facebook-icon", "instagram-icon", "doubleclick",
    "linktr.ee/og/image",
)

PT_EN_EQUIV_TOKENS = {
    "south": "sul",
    "seven": "sete",
    "north": "norte",
    "east": "leste",
    "west": "oeste",
    "gold": "ouro",
    "star": "estrela",
}


def norm_text(value: Any) -> str:
    if not isinstance(value, str):
        return ""
    nfkd = unicodedata.normalize("NFD", value)
    ascii_only = "".join(ch for ch in nfkd if unicodedata.category(ch) != "Mn")
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9\s]", " ", ascii_only.lower())).strip()


def digits_only(value: Any) -> str:
    if not isinstance(value, str):
        return ""
    return re.sub(r"\D", "", value)


class _PlainTextExtractor(HTMLParser):
    """Extracts visible HTML text while skipping script/style blocks."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self._skip_depth = 0
        self._chunks: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag.lower() in ("script", "style"):
            self._skip_depth += 1

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() in ("script", "style") and self._skip_depth > 0:
            self._skip_depth -= 1

    def handle_data(self, data: str) -> None:
        if self._skip_depth == 0 and data:
            self._chunks.append(data)

    def get_text(self) -> str:
        return re.sub(r"\s+", " ", " ".join(self._chunks)).strip()


def _has_url_host(url: str, *hosts: str) -> bool:
    raw = str(url or "").strip()
    if not raw:
        return False
    parsed = urllib.parse.urlparse(raw if "://" in raw else f"https://{raw}")
    host = (parsed.hostname or "").lower()
    return any(host == h or host.endswith(f".{h}") for h in hosts)


def _extract_instagram_handle_from_url(url: str) -> str | None:
    raw = str(url or "").strip()
    if not raw:
        return None
    parsed = urllib.parse.urlparse(raw if "://" in raw else f"https://{raw}")
    host = (parsed.hostname or "").lower()
    if host == "instagram.com" or host.endswith(".instagram.com"):
        handle = parsed.path.strip("/").split("/")[0]
        if handle and handle not in ("p", "reel", "stories", "explore"):
            return f"@{handle.lstrip('@')}"
    return None


def significant_tokens(name: Any) -> set[str]:
    tokens = set()
    for t in norm_text(name).split():
        if len(t) > 2 and t not in NAME_STOPWORDS:
            tokens.add(PT_EN_EQUIV_TOKENS.get(t, t))
    return tokens


def is_valid_brazil_coord(lat: Any, lon: Any) -> bool:
    if not isinstance(lat, (int, float)) or not isinstance(lon, (int, float)):
        return False
    if math.isnan(lat) or math.isnan(lon) or math.isinf(lat) or math.isinf(lon):
        return False
    if lat == 0 and lon == 0:
        return False
    return BR_LAT_MIN <= float(lat) <= BR_LAT_MAX and BR_LON_MIN <= float(lon) <= BR_LON_MAX


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return round(2 * r * math.atan2(math.sqrt(a), math.sqrt(1 - a)), 1)


def normalize_br_phone(raw: Any) -> dict[str, Any] | None:
    """Normalizes Brazilian landline (10 digits) and mobile (11 digits with 9) numbers."""
    if not isinstance(raw, str):
        return None
    dg = digits_only(raw)
    if not dg:
        return None
    if dg.startswith("00"):
        return None
    if dg.startswith("0") and len(dg) in (11, 12):
        dg = dg[1:]
    if dg.startswith("55") and len(dg) in (12, 13):
        dg = dg[2:]
    if len(dg) not in (10, 11):
        return None
    ddd = dg[:2]
    if ddd[0] == "0" or ddd[1] == "0":
        return None
    local = dg[2:]
    if len(dg) == 11:
        if local[0] != "9":
            return None
        display = f"({ddd}) {local[:5]}-{local[5:]}"
        is_mobile = True
    else:
        if local[0] not in {"2", "3", "4", "5"}:
            return None
        display = f"({ddd}) {local[:4]}-{local[4:]}"
        is_mobile = False
    return {
        "display": display,
        "digits": dg,
        "e164": f"55{dg}",
        "is_mobile": is_mobile,
    }


def phone_canonical_digits(raw: Any) -> str:
    norm = normalize_br_phone(raw)
    if norm:
        return norm["digits"]
    dg = digits_only(raw)
    if dg.startswith("55") and len(dg) in (12, 13):
        dg = dg[2:]
    return dg


def format_cep(cep_digits: str) -> str:
    dg = digits_only(cep_digits)
    if len(dg) == 8:
        return f"{dg[:5]}-{dg[5:]}"
    return ""


CANONICAL_SURFACES = {
    "synthetic_grass",
    "natural_grass",
    "wood",
    "sand",
    "concrete",
    "multisport",
}


def normalize_surface(raw: Any) -> str | None:
    if isinstance(raw, str) and raw.strip() in CANONICAL_SURFACES:
        return raw.strip()
    s = norm_text(raw)
    if not s:
        return None
    if "sintet" in s or "synthetic" in s or "artificial" in s or "society" in s or "turf" in s:
        return "synthetic_grass"
    if "natural" in s or ("grama" in s and "sintet" not in s) or ("grass" in s and "synthetic" not in s):
        return "natural_grass"
    if "madeira" in s or "taco" in s or "wood" in s or "parquet" in s:
        return "wood"
    if "areia" in s or "sand" in s or "futevolei" in s or "beach" in s:
        return "sand"
    if "cimento" in s or "concreto" in s or "concrete" in s or "asphalt" in s:
        return "concrete"
    if "poli" in s or "salao" in s or "futsal" in s or "acrylic" in s or "tart" in s or "multisport" in s:
        return "multisport"
    return None


def normalize_amenity_key(raw: Any) -> str | None:
    if not isinstance(raw, str):
        return None
    ascii_s = norm_text(raw)
    if not ascii_s:
        return None
    return re.sub(r"[^a-z0-9]+", "_", ascii_s).strip("_") or None


def infer_timezone_from_uf(uf: Any) -> str | None:
    if not isinstance(uf, str):
        return None
    return UF_TO_TIMEZONE.get(uf.strip().upper())


def _expand_osm_day_tokens(day_expr: str) -> list[str]:
    osm_days = {"mo": "mon", "tu": "tue", "we": "wed", "th": "thu", "fr": "fri", "sa": "sat", "su": "sun"}
    pt_days = {"seg": "mon", "ter": "tue", "qua": "wed", "qui": "thu", "sex": "fri", "sab": "sat", "dom": "sun"}
    mapping = {**osm_days, **pt_days}
    out: list[str] = []
    for part in re.split(r"[,/&]+", day_expr.lower()):
        part = part.strip()
        if "-" in part or " a " in part:
            bounds = re.split(r"\s*(?:-|a)\s*", part)
            if len(bounds) == 2:
                d1 = mapping.get(bounds[0][:3] if bounds[0][:3] in mapping else bounds[0][:2])
                d2 = mapping.get(bounds[1][:3] if bounds[1][:3] in mapping else bounds[1][:2])
                if d1 and d2:
                    i1, i2 = WEEKDAY_KEYS.index(d1), WEEKDAY_KEYS.index(d2)
                    if i1 <= i2:
                        out.extend(WEEKDAY_KEYS[i1:i2 + 1])
                    else:
                        out.extend(WEEKDAY_KEYS[i1:] + WEEKDAY_KEYS[:i2 + 1])
                    continue
        d = mapping.get(part[:3] if part[:3] in mapping else part[:2])
        if d:
            out.append(d)
    return out


def parse_hours_string_to_by_day(horarios: Any) -> tuple[str | None, str | None, dict[str, Any] | None]:
    """Converts string/dict operating hours like '08:00-23:00', 'seg-sab 08:00-23:00', or OSM 'Mo-Fr 08:00-22:00; Sa 09:00-18:00'."""
    pt_key_map = {
        "segunda": "mon", "terca": "tue", "terça": "tue", "quarta": "wed",
        "quinta": "thu", "sexta": "fri", "sabado": "sat", "sábado": "sat", "domingo": "sun",
    }
    if isinstance(horarios, dict):
        by_day: dict[str, Any] = {}
        for raw_k, raw_v in horarios.items():
            k = pt_key_map.get(str(raw_k).strip().lower(), str(raw_k).strip().lower())
            if k not in WEEKDAY_KEYS:
                continue
            if isinstance(raw_v, dict):
                by_day[k] = {
                    "open": str(raw_v.get("open") or "08:00"),
                    "close": str(raw_v.get("close") or "23:00"),
                    "closed": bool(raw_v.get("closed", False)),
                }
            elif isinstance(raw_v, str):
                m = re.match(r"^\s*(\d{1,2}):(\d{2})\s*-\s*(\d{1,2}):(\d{2})\s*$", raw_v)
                if m:
                    by_day[k] = {
                        "open": f"{int(m.group(1)):02d}:{m.group(2)}",
                        "close": f"{int(m.group(3)):02d}:{m.group(4)}",
                        "closed": False,
                    }
        if by_day:
            for k in WEEKDAY_KEYS:
                if k not in by_day:
                    by_day[k] = {"open": "08:00", "close": "23:00", "closed": True}
            first_open = next((by_day[k]["open"] for k in WEEKDAY_KEYS if not by_day[k].get("closed")), None)
            first_close = next((by_day[k]["close"] for k in WEEKDAY_KEYS if not by_day[k].get("closed")), None)
            return first_open, first_close, by_day
        return None, None, None

    if not isinstance(horarios, str) or not horarios.strip():
        return None, None, None

    txt = horarios.strip()
    if txt == "24/7":
        by_day = {k: {"open": "00:00", "close": "23:59", "closed": False} for k in WEEKDAY_KEYS}
        return "00:00", "23:59", by_day

    # Multi-segment OSM / structured hours separated by ";"
    if ";" in txt:
        by_day = {}
        for seg in txt.split(";"):
            seg = seg.strip()
            if not seg:
                continue
            m_seg = re.match(
                r"^([A-Za-zÀ-ú,\-/\s]+?)\s+(2[0-3]|[01]?\d):([0-5]\d)\s*-\s*(2[0-4]|[01]?\d):([0-5]\d)$",
                seg,
            )
            if m_seg:
                days = _expand_osm_day_tokens(m_seg.group(1))
                open_t = f"{int(m_seg.group(2)):02d}:{m_seg.group(3)}"
                close_h = 23 if int(m_seg.group(4)) == 24 else int(m_seg.group(4))
                close_m = "59" if int(m_seg.group(4)) == 24 else m_seg.group(5)
                close_t = f"{close_h:02d}:{close_m}"
                for d in days:
                    by_day[d] = {"open": open_t, "close": close_t, "closed": False}
            elif "off" in seg.lower() or "fechado" in seg.lower():
                day_part = re.sub(r"\b(off|fechado)\b", "", seg, flags=re.I).strip()
                for d in _expand_osm_day_tokens(day_part):
                    by_day[d] = {"open": "08:00", "close": "23:00", "closed": True}
        if by_day:
            for k in WEEKDAY_KEYS:
                if k not in by_day:
                    by_day[k] = {"open": "08:00", "close": "23:00", "closed": True}
            first_open = next((by_day[k]["open"] for k in WEEKDAY_KEYS if not by_day[k].get("closed")), None)
            first_close = next((by_day[k]["close"] for k in WEEKDAY_KEYS if not by_day[k].get("closed")), None)
            return first_open, first_close, by_day

    m = re.search(
        r"\b(2[0-3]|[01]?\d)(?:[:h]([0-5]\d))?(?!\d)\s*(?:-|a|às|as|ate|até)\s*(2[0-4]|[01]?\d)(?:[:h]([0-5]\d))?(?!\d)",
        txt,
        re.I,
    )
    if not m:
        return None, None, None
    open_t = f"{int(m.group(1)):02d}:{m.group(2) or '00'}"
    ch = int(m.group(3))
    cm = m.group(4) or "00"
    if ch == 24:
        ch, cm = 23, "59"
    close_t = f"{ch:02d}:{cm}"

    low = norm_text(txt)
    closed_sun = "seg a sab" in low or "seg sab" in low or "fecha dom" in low or "mo sa" in low
    closed_weekend = "seg a sex" in low or "seg sex" in low or "mo fr" in low
    by_day = {}
    for k in WEEKDAY_KEYS:
        is_closed = (closed_sun and k == "sun") or (closed_weekend and k in {"sat", "sun"})
        by_day[k] = {"open": open_t, "close": close_t, "closed": is_closed}
    return open_t, close_t, by_day


def compute_completeness(loc: dict[str, Any], fields_count: int, has_priced_field: bool) -> tuple[int, list[str]]:
    """Mirrors backend computeLocationCompletenessScore (weights sum to 100)."""
    cep_digits = digits_only(loc.get("cep"))
    has_contact = any(
        isinstance(loc.get(k), str) and loc[k].strip()
        for k in ("phone", "whatsapp", "website", "instagram")
    )
    by_day = loc.get("opening_hours_by_day")
    ot = str(loc.get("opening_time") or "").strip()
    ct = str(loc.get("closing_time") or "").strip()
    has_hours = bool(
        (isinstance(by_day, dict) and len(by_day) > 0)
        or (ot and ct and not (ot == "08:00" and ct == "23:59"))
    )
    photos = loc.get("photos") if isinstance(loc.get("photos"), list) else []
    valid_photos = [p for p in photos if isinstance(p, str) and p.strip()]
    photo_cats = loc.get("photo_categories") if isinstance(loc.get("photo_categories"), dict) else {}
    has_cat_photos = any(isinstance(v, list) and len(v) > 0 for v in photo_cats.values())
    has_photos = bool(
        (isinstance(loc.get("photo_url"), str) and loc["photo_url"].strip())
        or len(valid_photos) > 0
        or has_cat_photos
    )
    amenities = loc.get("amenities") if isinstance(loc.get("amenities"), list) else []
    amenities_norm = loc.get("amenities_normalized") if isinstance(loc.get("amenities_normalized"), list) else []
    has_amenities = len(amenities) > 0 or len(amenities_norm) > 0

    lat = loc.get("latitude")
    lng = loc.get("longitude")
    has_geo = is_valid_brazil_coord(lat, lng)

    checks = [
        ("name", 8, isinstance(loc.get("name"), str) and len(loc["name"].strip()) >= 3),
        ("description", 8, isinstance(loc.get("description"), str) and len(loc["description"].strip()) >= 15),
        (
            "address",
            10,
            bool(
                isinstance(loc.get("address"), str) and loc["address"].strip()
                and isinstance(loc.get("city"), str) and loc["city"].strip()
                and isinstance(loc.get("state"), str) and loc["state"].strip()
            ),
        ),
        ("cep", 6, len(cep_digits) == 8),
        ("geolocation", 12, has_geo),
        ("contact", 10, has_contact),
        ("hours", 10, has_hours),
        ("photos", 10, has_photos),
        ("amenities", 8, has_amenities),
        ("fields", 12, fields_count > 0 or bool(loc.get("has_active_fields"))),
        ("pricing", 6, has_priced_field or (isinstance(loc.get("min_hourly_price_cents"), (int, float)) and loc["min_hourly_price_cents"] > 0)),
    ]

    score = 0
    missing = []
    for key, weight, ok in checks:
        if ok:
            score += weight
        else:
            missing.append(key)
    return min(100, max(0, score)), missing


def parse_image_dimensions(data: bytes) -> tuple[int, int] | None:
    """Parses (width, height) from PNG, GIF, JPEG, or WebP headers without external deps."""
    if len(data) < 24:
        return None
    # PNG
    if data[:8] == b"\x89PNG\r\n\x1a\n" and data[12:16] == b"IHDR":
        w, h = struct.unpack(">II", data[16:24])
        return w, h
    # GIF
    if data[:6] in (b"GIF87a", b"GIF89a"):
        w, h = struct.unpack("<HH", data[6:10])
        return w, h
    # WebP
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        chunk = data[12:16]
        if chunk == b"VP8 " and len(data) >= 30 and data[23:26] == b"\x9d\x01\x2a":
            w, h = struct.unpack("<HH", data[26:30])
            return w & 0x3FFF, h & 0x3FFF
        if chunk == b"VP8L" and len(data) >= 25 and data[20] == 0x2F:
            b = struct.unpack("<I", data[21:25])[0]
            return (b & 0x3FFF) + 1, ((b >> 14) & 0x3FFF) + 1
        if chunk == b"VP8X" and len(data) >= 30:
            w = int.from_bytes(data[24:27], "little") + 1
            h = int.from_bytes(data[27:30], "little") + 1
            return w, h
    # JPEG
    if data[:2] == b"\xff\xd8":
        idx = 2
        n = len(data)
        while idx + 4 < n:
            if data[idx] != 0xFF:
                idx += 1
                continue
            while idx < n and data[idx] == 0xFF:
                idx += 1
            if idx >= n:
                break
            marker = data[idx]
            idx += 1
            if marker in (0xD8, 0xD9, 0x01) or (0xD0 <= marker <= 0xD7):
                continue
            if idx + 2 > n:
                break
            seg_len = struct.unpack(">H", data[idx:idx + 2])[0]
            if seg_len < 2 or idx + seg_len > n:
                break
            if marker in (0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF):
                if idx + 7 <= n:
                    h, w = struct.unpack(">HH", data[idx + 3:idx + 7])
                    return w, h
            idx += seg_len
    return None


def is_candidate_image_url_clean(url: Any) -> bool:
    if not isinstance(url, str):
        return False
    u = url.strip()
    if not u.startswith(("http://", "https://")):
        return False
    low = u.lower()
    if any(tok in low for tok in BAD_IMAGE_URL_TOKENS):
        return False
    return True


def verify_image_url(url: str, cache: dict[str, Any], skip_network: bool = False) -> dict[str, Any]:
    """Verifies HTTP 200 + image/* content-type + minimum 320x200 dimensions & >=8KB bytes."""
    if not is_candidate_image_url_clean(url):
        return {"ok": False, "reason": "blocked_url_pattern"}
    if url in cache:
        return cache[url]
    if skip_network:
        return {"ok": False, "reason": "skip_network"}

    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "image/avif,image/webp,image/png,image/jpeg,*/*;q=0.8",
        },
    )
    res: dict[str, Any] = {"ok": False, "reason": "request_failed"}
    try:
        with urllib.request.urlopen(req, timeout=6.0) as resp:
            if resp.status != 200:
                res = {"ok": False, "reason": f"status_{resp.status}"}
            else:
                ctype = (resp.headers.get("Content-Type") or "").lower().split(";")[0].strip()
                if not ctype.startswith("image/") or "svg" in ctype or "icon" in ctype:
                    res = {"ok": False, "reason": f"bad_content_type:{ctype}"}
                else:
                    body = resp.read(1_500_000)
                    if len(body) < 8_000:
                        res = {"ok": False, "reason": f"too_small_bytes:{len(body)}"}
                    else:
                        dims = parse_image_dimensions(body)
                        if not dims:
                            res = {"ok": False, "reason": "unparseable_image_dimensions"}
                        else:
                            w, h = dims
                            ratio = w / h if h > 0 else 0
                            if w < 320 or h < 200 or ratio > 5.0 or ratio < 0.25:
                                res = {"ok": False, "reason": f"bad_dimensions:{w}x{h}"}
                            else:
                                res = {
                                    "ok": True,
                                    "url": resp.geturl() or url,
                                    "content_type": ctype,
                                    "width": w,
                                    "height": h,
                                    "bytes": len(body),
                                }
    except Exception as exc:
        res = {"ok": False, "reason": f"error:{type(exc).__name__}"}

    cache[url] = res
    return res


def _ascii_with_index_map(text: str) -> tuple[str, list[int]]:
    """Lowercases & strips accents while keeping a 1:1 char index map back to `text`."""
    chars: list[str] = []
    idx_map: list[int] = []
    for orig_i, ch in enumerate(text):
        decomposed = unicodedata.normalize("NFD", ch)
        for sub in decomposed:
            if unicodedata.category(sub) != "Mn":
                chars.append(sub.lower())
                idx_map.append(orig_i)
    return "".join(chars), idx_map


def extract_text_signals(text: str, strict_court_context: bool = True) -> dict[str, Any]:
    """Extracts verified amenities, surfaces, covered status and rain policy with literal quotes."""
    out: dict[str, Any] = {"evidence": {}}
    if not isinstance(text, str) or not text.strip():
        return out

    plain_clean = re.sub(r"\s+", " ", text).strip()
    plain_ascii, idx_map = _ascii_with_index_map(plain_clean)
    plain_low = norm_text(plain_clean)

    def _quote_for_span(ascii_start: int, ascii_end: int) -> str:
        if not idx_map or ascii_start < 0 or ascii_start >= len(idx_map):
            return plain_clean[:120]
        orig_s = idx_map[ascii_start]
        orig_e = idx_map[min(ascii_end - 1, len(idx_map) - 1)] + 1
        start = max(0, orig_s - 25)
        end = min(len(plain_clean), orig_e + 55)
        return plain_clean[start:end].strip()

    def _quote_for_regex(pat: str) -> str:
        m_q = re.search(pat, plain_ascii)
        if m_q:
            return _quote_for_span(m_q.start(), m_q.end())
        return plain_clean[:120]

    amenities = []
    amenity_cues = [
        ("parking", [r"\bestacionamento\b", r"\bparking\b"]),
        ("shower", [r"\bvestiarios?\b", r"\bduchas?\b", r"\bchuveiros?\b"]),
        ("locker_room", [r"\bvestiarios?\b"]),
        ("bbq", [r"\bchurrasqueiras?\b", r"\barea gourmet\b", r"\bespaco churrasco\b"]),
        ("bar", [r"\blanchonete\b", r"\bbar\b", r"\bcerveja\b", r"\bcantina\b", r"\brestaurante\b"]),
        ("lighting", [r"\biluminac(?:ao|ão)\b", r"\biluminad[ao]s?\b", r"\brefletores\b", r"\bled\b"]),
        ("wifi", [r"\bwi[- ]?fi\b"]),
        ("bleachers", [r"\barquibancada\b"]),
        ("kids_area", [r"\bespaco kids\b", r"\bbrinquedos\b", r"\bparquinho\b"]),
    ]
    matched_quotes: list[str] = []
    for key, pats in amenity_cues:
        for pat in pats:
            m_a = re.search(pat, plain_ascii)
            if m_a:
                amenities.append(key)
                if len(matched_quotes) < 3:
                    matched_quotes.append(_quote_for_span(m_a.start(), m_a.end()))
                break
    if amenities:
        out["amenities"] = sorted(set(amenities))
        out["evidence"]["amenities"] = " | ".join(matched_quotes)[:180]

    # Coverage / rain policy (strictly require court/field context — never match "piscina coberta" or "área coberta para eventos")
    court_covered_patterns = [
        r"\b(?:quadras?|campos?|society|futsal|canchas?)\s+(?:(?:de|em|com)\s+[a-z0-9]+\s+){0,4}cobert[ao]s?\b",
        r"\bcobert[ao]s?\s+(?:para\s+)?(?:futebol|society|futsal|jogos)\b",
        r"\bestrutura\s+coberta\s+(?:para\s+)?(?:quadras?|campos?|jogos|futebol|society|futsal)\b",
        r"\b(?:futebol\s+indoor|ginasio(?:\s+poliesportivo|\s+de\s+esportes)?|complexo\s+(?:esportivo\s+)?(?:completamente|totalmente)\s+coberto)\b",
    ]
    if not strict_court_context:
        court_covered_patterns.append(r"\b(?:coberta|cobertas|coberto|cobertos)\b")

    non_court_ctx = re.compile(r"\b(?:piscina|area\s+coberta|espaco\s+coberto|churrasqueira|mesas|eventos|festa|bar)\b")
    for pat in court_covered_patterns:
        for m_c in re.finditer(pat, plain_ascii):
            window = plain_ascii[max(0, m_c.start() - 25):min(len(plain_ascii), m_c.end() + 25)]
            if "descobert" in window:
                continue
            if strict_court_context and non_court_ctx.search(window):
                # Allow only if quadra/campo/society/futsal is directly adjacent in the matched group
                if not re.search(r"\b(?:quadras?|campos?|society|futsal|indoor|ginasio)\b", m_c.group(0)):
                    continue
            if not strict_court_context and non_court_ctx.search(window) and not re.search(r"\b(?:quadras?|campos?|society|futsal|indoor|ginasio)\b", window):
                continue
            out["has_covered_field"] = True
            out["rain_policy"] = "COVERED"
            out["evidence"]["rain_policy"] = _quote_for_span(m_c.start(), m_c.end())
            break
        if "rain_policy" in out:
            break

    uncovered_hints = ("descoberta", "descobertas", "aberta", "abertas")
    if "rain_policy" not in out:
        outdoor_patterns = [
            ("FREE_RESCHEDULE", r"(?:em caso de chuva|chuva)[^.]{0,60}(?:remarc|reagend)"),
            ("FREE_RESCHEDULE", r"(?:remarcacao|reagendamento)[^.]{0,40}gratuit[^.]{0,40}chuva"),
            ("CREDIT", r"(?:em caso de chuva|chuva)[^.]{0,60}credito"),
            ("NO_REFUND", r"(?:em caso de chuva|chuva)[^.]{0,60}(?:sem reembolso|nao reembols|nao devolv)"),
        ]
        for policy, pat in outdoor_patterns:
            m = re.search(pat, plain_ascii)
            if m:
                out["rain_policy"] = policy
                out["evidence"]["rain_policy"] = _quote_for_span(m.start(), m.end())
                break
        if "rain_policy" not in out and any(u in plain_low for u in uncovered_hints):
            out["has_uncovered_hint"] = True

    surfaces = []
    surface_patterns = [
        ("synthetic_grass", r"\b(?:grama|gramado|piso)\s+sintetic[ao]\b"),
        ("natural_grass", r"(?<!diferente da )(?<!ao inves da )(?<!melhor que )(?<!substitui a )\b(?:grama|gramado)\s+natural\b"),
        ("sand", r"\b(?:quadras?|campos?|piso)\s+de\s+areia\b"),
        ("wood", r"\b(?:piso\s+(?:de\s+)?madeira|taco\s+de\s+madeira|quadra\s+de\s+taco)\b"),
        ("multisport", r"\b(?:piso\s+(?:poliesportivo|modular)|quadra\s+poliesportiva)\b"),
        ("concrete", r"\b(?:quadra|piso)\s+de\s+(?:cimento|concreto)\b"),
    ]
    for surf_key, pat in surface_patterns:
        if re.search(pat, plain_ascii):
            if surf_key not in surfaces:
                surfaces.append(surf_key)
    if surfaces:
        out["surfaces"] = surfaces

    return out


def _flatten_jsonld_items(parsed: Any) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []
    if isinstance(parsed, list):
        for el in parsed:
            items.extend(_flatten_jsonld_items(el))
    elif isinstance(parsed, dict):
        items.append(parsed)
        if isinstance(parsed.get("@graph"), list):
            items.extend(_flatten_jsonld_items(parsed["@graph"]))
    return items


def _parse_jsonld_opening_hours_spec(spec: Any) -> dict[str, Any] | None:
    if not isinstance(spec, list):
        return None
    day_map = {
        "monday": "mon", "tuesday": "tue", "wednesday": "wed",
        "thursday": "thu", "friday": "fri", "saturday": "sat", "sunday": "sun",
        "mon": "mon", "tue": "tue", "wed": "wed", "thu": "thu", "fri": "fri", "sat": "sat", "sun": "sun",
    }
    by_day: dict[str, Any] = {}
    for entry in spec:
        if not isinstance(entry, dict):
            continue
        opens = str(entry.get("opens") or "").strip()[:5]
        closes = str(entry.get("closes") or "").strip()[:5]
        if not re.match(r"^\d{2}:\d{2}$", opens) or not re.match(r"^\d{2}:\d{2}$", closes):
            continue
        days_raw = entry.get("dayOfWeek")
        days_list = days_raw if isinstance(days_raw, list) else [days_raw]
        for d in days_list:
            if not isinstance(d, str):
                continue
            token = d.rsplit("/", 1)[-1].strip().lower()
            wk = day_map.get(token)
            if wk:
                by_day[wk] = {"open": opens, "close": closes, "closed": False}
    if not by_day:
        return None
    for k in WEEKDAY_KEYS:
        if k not in by_day:
            by_day[k] = {"open": "08:00", "close": "23:00", "closed": True}
    return by_day


def extract_website_signals(html_text: str, url: str) -> dict[str, Any]:
    """Extracts structured contact, hours, amenities, surface, rain cues & candidate photos with literal quotes."""
    signals: dict[str, Any] = {"source_url": url, "evidence": {}, "photo_candidates": []}
    if not html_text:
        return signals

    def _add_photo_candidate(raw_img: Any, category: str = "quadras") -> None:
        if isinstance(raw_img, list):
            for x in raw_img[:4]:
                _add_photo_candidate(x, category)
            return
        if isinstance(raw_img, dict):
            raw_img = raw_img.get("url") or raw_img.get("contentUrl")
        if not isinstance(raw_img, str) or not raw_img.strip():
            return
        abs_url = urllib.parse.urljoin(url, html_lib.unescape(raw_img.strip()))
        if is_candidate_image_url_clean(abs_url):
            if not any(c["url"] == abs_url for c in signals["photo_candidates"]):
                signals["photo_candidates"].append({"url": abs_url, "category": category})

    # 1) JSON-LD scripts (including @graph)
    for match in re.finditer(r'<script[^>]+type=["\']application/ld\+json["\'][^>]*>(.*?)</script[^>]*>', html_text, re.I | re.S):
        raw_json = match.group(1).strip()
        try:
            parsed = json.loads(raw_json)
            for item in _flatten_jsonld_items(parsed):
                if isinstance(item.get("telephone"), str) and item["telephone"].strip():
                    signals.setdefault("phone", item["telephone"].strip())
                    signals["evidence"]["phone"] = f'JSON-LD telephone: "{item["telephone"].strip()[:80]}"'
                if isinstance(item.get("openingHours"), (str, list)):
                    oh = "; ".join(item["openingHours"]) if isinstance(item["openingHours"], list) else str(item["openingHours"])
                    if isinstance(oh, str) and oh.strip():
                        signals.setdefault("raw_hours", oh.strip())
                        signals["evidence"]["hours"] = f'JSON-LD openingHours: "{oh.strip()[:100]}"'
                if "openingHoursSpecification" in item and "opening_hours_by_day" not in signals:
                    spec_by_day = _parse_jsonld_opening_hours_spec(item["openingHoursSpecification"])
                    if spec_by_day:
                        signals["opening_hours_by_day"] = spec_by_day
                        signals["evidence"]["hours"] = "JSON-LD openingHoursSpecification"
                geo = item.get("geo")
                if isinstance(geo, dict) and geo.get("latitude") and geo.get("longitude"):
                    try:
                        lat, lng = float(geo["latitude"]), float(geo["longitude"])
                        if is_valid_brazil_coord(lat, lng):
                            signals.setdefault("latitude", lat)
                            signals.setdefault("longitude", lng)
                            signals["evidence"]["geolocation"] = f"JSON-LD geo: ({lat}, {lng})"
                    except (TypeError, ValueError):
                        pass
                desc = item.get("description")
                if isinstance(desc, str) and len(desc.strip()) >= 20:
                    signals.setdefault("description", html_lib.unescape(desc.strip())[:400])
                for img_k in ("image", "photo"):
                    if img_k in item:
                        _add_photo_candidate(item[img_k], "quadras")
        except json.JSONDecodeError:
            continue

    # 2) WhatsApp link
    wa_m = re.search(
        r"(?:wa\.me/|api\.whatsapp\.com/send\?(?:[^\"']*?&)?phone=|web\.whatsapp\.com/send\?(?:[^\"']*?&)?phone=)(\+?55\d{10,11}|\d{10,11})",
        html_text,
        re.I,
    )
    if wa_m:
        signals["whatsapp"] = digits_only(wa_m.group(1))
        signals["evidence"]["whatsapp"] = wa_m.group(0)[:100]

    # 3) tel: link fallback
    if "phone" not in signals:
        tel_m = re.search(r'href=["\']tel:([^"\']+)["\']', html_text, re.I)
        if tel_m and normalize_br_phone(tel_m.group(1)):
            signals["phone"] = tel_m.group(1).strip()
            signals["evidence"]["phone"] = f'tel link: "{tel_m.group(1).strip()[:50]}"'

    # 4) Instagram handle
    for ig_m in re.finditer(r"https?://(?:www\.)?instagram\.com/([A-Za-z0-9_.]{2,35})", html_text, re.I):
        handle_raw = ig_m.group(1).strip("/")
        if handle_raw.lower() not in {"p", "reel", "reels", "explore", "accounts", "stories", "share", "tv"}:
            signals["instagram"] = f"@{handle_raw}"
            signals["evidence"]["instagram"] = ig_m.group(0)[:100]
            break

    # 5) og:image / twitter:image / venue <img> tags
    for meta_pat in (
        r'<meta[^>]+(?:property|name)=["\']og:image(?::secure_url)?["\'][^>]+content=["\']([^"\']+)["\']',
        r'<meta[^>]+content=["\']([^"\']+)["\'][^>]+(?:property|name)=["\']og:image(?::secure_url)?["\']',
        r'<meta[^>]+(?:property|name)=["\']twitter:image["\'][^>]+content=["\']([^"\']+)["\']',
    ):
        for mm in re.finditer(meta_pat, html_text, re.I):
            _add_photo_candidate(mm.group(1), "estrutura")

    for img_m in re.finditer(r'<img\b([^>]+)>', html_text, re.I):
        attrs = img_m.group(1)
        src_m = re.search(r'(?:data-src|src)=["\']([^"\']+)["\']', attrs, re.I)
        alt_m = re.search(r'alt=["\']([^"\']*)["\']', attrs, re.I)
        cls_m = re.search(r'class=["\']([^"\']*)["\']', attrs, re.I)
        if not src_m:
            continue
        ctx = f"{alt_m.group(1) if alt_m else ''} {cls_m.group(1) if cls_m else ''} {src_m.group(1)}".lower()
        if any(k in ctx for k in ("quadra", "campo", "society", "futsal", "arena", "grama", "estrutura", "espaco", "locacao")):
            _add_photo_candidate(src_m.group(1), "quadras")

    # 6) Extract visible text for literal keyword quotes without regex tag-stripping
    extractor = _PlainTextExtractor()
    try:
        extractor.feed(html_text)
        extractor.close()
        plain = extractor.get_text()
    except Exception:
        plain = ""

    if "description" not in signals:
        meta_m = re.search(r'<meta[^>]+name=["\']description["\'][^>]+content=["\']([^"\']{20,300})["\']', html_text, re.I)
        if meta_m:
            signals["description"] = html_lib.unescape(meta_m.group(1).strip())

    # Visible BR phone fallback
    if "phone" not in signals:
        ph_m = re.search(r"\(?\b([1-9]{2})\)?[\s.\-]*(9?\d{4})[\s.\-]+(\d{4})\b", plain)
        if ph_m:
            cand_raw = f"({ph_m.group(1)}) {ph_m.group(2)}-{ph_m.group(3)}"
            if normalize_br_phone(cand_raw):
                signals["phone"] = cand_raw
                signals["evidence"]["phone"] = f'HTML text: "{ph_m.group(0)}"'

    # Visible operating hours fallback
    if "raw_hours" not in signals and "opening_hours_by_day" not in signals:
        hr_m = re.search(
            r"(?:seg(?:unda)?(?:\s*(?:a|-)\s*(?:sex(?:ta)?|sab(?:ado|ado)?|dom(?:ingo)?))?|todos os dias|horario[^:]{0,20}:)\s*[^.]{0,20}?\b(2[0-3]|[01]?\d)(?:[:h]([0-5]\d))?\s*(?:-|a|às|as|ate|até)\s*(2[0-4]|[01]?\d)(?:[:h]([0-5]\d))?",
            plain,
            re.I,
        )
        if hr_m:
            signals["raw_hours"] = hr_m.group(0)[:100]
            signals["evidence"]["hours"] = f'HTML text: "{hr_m.group(0)[:100]}"'

    text_sig = extract_text_signals(plain)
    for k in ("amenities", "has_covered_field", "rain_policy", "surfaces"):
        if k in text_sig:
            signals[k] = text_sig[k]
    signals["evidence"].update(text_sig.get("evidence", {}))

    return signals


def http_get_json_status(url: str, timeout: float = 6.0) -> tuple[bool, Any | None]:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            if resp.status != 200:
                return False, None
            return True, json.loads(resp.read().decode("utf-8", errors="replace"))
    except Exception:
        return False, None


def http_get_json(url: str, timeout: float = 6.0) -> Any | None:
    ok, data = http_get_json_status(url, timeout=timeout)
    return data if ok else None


def http_post_json(url: str, data_bytes: bytes, timeout: float = 15.0) -> Any | None:
    req = urllib.request.Request(
        url,
        data=data_bytes,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "application/json",
            "Content-Type": "application/x-www-form-urlencoded",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            if resp.status != 200:
                return None
            return json.loads(resp.read().decode("utf-8", errors="replace"))
    except Exception:
        return None


def http_get_text(url: str, timeout: float = 5.0) -> str | None:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            if resp.status != 200:
                return None
            ctype = resp.headers.get("Content-Type", "")
            if "pdf" in ctype.lower() or "image/" in ctype.lower():
                return None
            return resp.read(450_000).decode("utf-8", errors="replace")
    except Exception:
        return None


def load_cache(path: str) -> dict[str, Any]:
    if os.path.exists(path):
        try:
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
                if isinstance(data, dict):
                    return data
        except Exception:
            pass
    return {}


def save_cache(path: str, data: dict[str, Any]) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)


def infer_modality_and_surface(text: str, raw_piso: str | None = None) -> tuple[str, str | None, bool]:
    low = norm_text(f"{text} {raw_piso or ''}")
    is_covered = bool(
        re.search(r"\b(?:quadras?|campos?|society|futsal|canchas?)\s+(?:(?:de|em|com)\s+\w+\s+){0,4}cobert[ao]s?\b", low)
        or re.search(r"\b(?:ginasio|indoor)\b", low)
        or (raw_piso and re.search(r"\bcobert[ao]s?\b", norm_text(raw_piso)))
    ) and "descobert" not in low
    surface = normalize_surface(raw_piso) or normalize_surface(low)
    if "areia" in low or "futevolei" in low or "beach" in low:
        return "AREIA", surface or "sand", is_covered
    if "futsal" in low or "salao" in low or "ginasio" in low:
        return "FUTSAL", surface or "multisport", is_covered
    if "campo" in low and "society" not in low and "sintet" not in low:
        return "CAMPO", surface or "natural_grass", is_covered
    return "SOCIETY", surface or "synthetic_grass", is_covered


def load_curated_datasets(
    repo_root: str,
) -> tuple[dict[tuple[str, str], dict[str, Any]], dict[str, dict[str, Any]], list[dict[str, Any]]]:
    by_city_name: dict[tuple[str, str], dict[str, Any]] = {}
    by_phone_tail: dict[str, dict[str, Any]] = {}
    all_curated: list[dict[str, Any]] = []
    for path in sorted(glob.glob(os.path.join(repo_root, "scripts/data/venues-*.json"))):
        try:
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
        except Exception:
            continue
        if data.get("modo") == "enriquecimento":
            continue
        default_city = (data.get("cidade") or "").strip()
        for v in data.get("venues", []):
            end = v.get("endereco") or {}
            city = (end.get("cidade") or default_city).strip()
            name = (v.get("nome") or "").strip()
            if not name or not city:
                continue
            v_copy = dict(v)
            v_copy["_source_file"] = os.path.basename(path)
            v_copy["_resolved_city"] = city
            all_curated.append(v_copy)
            by_city_name[(norm_text(city), norm_text(name))] = v_copy
            for ph_key in ("telefone", "whatsapp"):
                dg = phone_canonical_digits(v.get(ph_key))
                if len(dg) >= 8:
                    by_phone_tail[dg[-8:]] = v_copy
    return by_city_name, by_phone_tail, all_curated


def load_osm_candidates(repo_root: str) -> dict[str, list[dict[str, Any]]]:
    by_city: dict[str, list[dict[str, Any]]] = {}
    for path in sorted(glob.glob(os.path.join(repo_root, "scripts/data/osm-candidates/*.json"))):
        try:
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
        except Exception:
            continue
        default_city = data.get("cidade") or ""
        for v in data.get("venues", []):
            city = norm_text((v.get("endereco") or {}).get("cidade") or default_city)
            if city:
                by_city.setdefault(city, []).append(v)
    return by_city


def match_osm_candidate(loc_data: dict[str, Any], osm_by_city: dict[str, list[dict[str, Any]]]) -> dict[str, Any] | None:
    city_key = norm_text(loc_data.get("city"))
    candidates = osm_by_city.get(city_key, [])
    if not candidates:
        return None
    target_tokens = significant_tokens(loc_data.get("name"))
    target_norm = norm_text(loc_data.get("name"))
    if not target_tokens and not target_norm:
        return None

    best = None
    best_score = 0.0
    for c in candidates:
        c_norm = norm_text(c.get("nome"))
        if c_norm == target_norm:
            return c
        c_tokens = significant_tokens(c.get("nome"))
        if not target_tokens or not c_tokens:
            continue
        inter = len(target_tokens & c_tokens)
        union = len(target_tokens | c_tokens)
        jaccard = inter / union if union else 0.0
        if jaccard >= 0.65 and jaccard > best_score:
            best_score = jaccard
            best = c
    return best


def fetch_overpass_tags_batch(
    osm_refs: list[tuple[str, int]],
    cache: dict[str, Any],
) -> None:
    """Batch-fetches OSM element tags via Overpass API for matched osm-candidates."""
    missing = [(t, oid) for (t, oid) in osm_refs if f"{t}/{oid}" not in cache and t in ("node", "way", "relation")]
    if not missing:
        return
    for i in range(0, len(missing), 40):
        chunk = missing[i:i + 40]
        parts = [f"{t}({oid});" for (t, oid) in chunk]
        query = f"[out:json][timeout:15];({''.join(parts)});out tags center;"
        payload = urllib.parse.urlencode({"data": query}).encode("utf-8")
        resp = http_post_json("https://overpass-api.de/api/interpreter", payload, timeout=18.0)
        if isinstance(resp, dict) and isinstance(resp.get("elements"), list):
            seen_keys = set()
            for el in resp["elements"]:
                key = f"{el.get('type')}/{el.get('id')}"
                seen_keys.add(key)
                center = el.get("center") or {}
                lat = el.get("lat") if el.get("lat") is not None else center.get("lat")
                lon = el.get("lon") if el.get("lon") is not None else center.get("lon")
                cache[key] = {
                    "tags": el.get("tags") or {},
                    "lat": float(lat) if lat is not None else None,
                    "lon": float(lon) if lon is not None else None,
                }
            for t, oid in chunk:
                k = f"{t}/{oid}"
                if k not in seen_keys:
                    cache[k] = {}


def fetch_cep_info(cep_digits: str, cache: dict[str, Any]) -> dict[str, Any] | None:
    if cep_digits in cache:
        return cache[cep_digits]

    res = None
    b_data = http_get_json(f"https://brasilapi.com.br/api/cep/v2/{cep_digits}")
    if isinstance(b_data, dict) and b_data.get("cep"):
        coords = (b_data.get("location") or {}).get("coordinates") or {}
        lat = coords.get("latitude")
        lng = coords.get("longitude")
        try:
            lat_f = float(lat) if lat is not None else None
            lng_f = float(lng) if lng is not None else None
        except (TypeError, ValueError):
            lat_f, lng_f = None, None
        res = {
            "source": "brasilapi_cep_v2",
            "cep": cep_digits,
            "street": b_data.get("street") or None,
            "neighborhood": b_data.get("neighborhood") or None,
            "city": b_data.get("city") or None,
            "state": b_data.get("state") or None,
            "latitude": lat_f if is_valid_brazil_coord(lat_f, lng_f) else None,
            "longitude": lng_f if is_valid_brazil_coord(lat_f, lng_f) else None,
        }
    else:
        v_data = http_get_json(f"https://viacep.com.br/ws/{cep_digits}/json/")
        if isinstance(v_data, dict) and not v_data.get("erro"):
            res = {
                "source": "viacep",
                "cep": cep_digits,
                "street": v_data.get("logradouro") or None,
                "neighborhood": v_data.get("bairro") or None,
                "city": v_data.get("localidade") or None,
                "state": v_data.get("uf") or None,
                "latitude": None,
                "longitude": None,
            }

    cache[cep_digits] = res
    return res


def fetch_awesomeapi_cep(cep_digits: str, cache: dict[str, Any]) -> dict[str, Any] | None:
    """Queries cep.awesomeapi.com.br which provides street-accurate BR CEP coordinates."""
    if len(cep_digits) != 8 or cep_digits.endswith("000"):
        return None
    if cep_digits in cache:
        return cache[cep_digits]
    ok, data = http_get_json_status(f"https://cep.awesomeapi.com.br/json/{cep_digits}", timeout=6.0)
    if not ok:
        return None
    res = None
    if isinstance(data, dict) and data.get("cep"):
        try:
            lat_f = float(data["lat"]) if data.get("lat") is not None else None
            lng_f = float(data["lng"]) if data.get("lng") is not None else None
        except (TypeError, ValueError):
            lat_f, lng_f = None, None
        if is_valid_brazil_coord(lat_f, lng_f) and (data.get("address") or "").strip():
            res = {
                "source": "awesomeapi_cep",
                "cep": cep_digits,
                "street": (data.get("address") or "").strip() or None,
                "neighborhood": (data.get("district") or "").strip() or None,
                "city": (data.get("city") or "").strip() or None,
                "state": (data.get("state") or "").strip() or None,
                "latitude": lat_f,
                "longitude": lng_f,
            }
    cache[cep_digits] = res
    return res


def detect_city_centroid_cep_coords(cep_cache: dict[str, Any]) -> set[tuple[str, float, float]]:
    """Identifies coordinates shared by >=2 distinct CEPs in the same city (city-level fallback)."""
    counts: dict[tuple[str, float, float], set[str]] = defaultdict(set)
    for cep_dg, info in cep_cache.items():
        if not isinstance(info, dict):
            continue
        lat, lon = info.get("latitude"), info.get("longitude")
        city = norm_text(info.get("city"))
        if city and is_valid_brazil_coord(lat, lon):
            counts[(city, round(float(lat), 4), round(float(lon), 4))].add(cep_dg)
    return {k for k, ceps in counts.items() if len(ceps) >= 2}


def search_viacep_by_address(
    street: str,
    city: str,
    state: str,
    neighborhood: str,
    cache: dict[str, Any],
) -> dict[str, Any] | None:
    """Looks up CEP via ViaCEP ws/{UF}/{Cidade}/{Logradouro}/json/ when street+city+state are known."""
    st_clean = re.sub(r",.*$", "", street or "").strip()
    st_clean = re.sub(r"\b(?:n[ºo°]?|km)\s*\d+.*$", "", st_clean, flags=re.I).strip()
    st_clean = re.sub(r"\s+\d+$", "", st_clean).strip()
    st_no_prefix = re.sub(r"^(?:r\.?|rua|av\.?|avenida|tv\.?|travessa|rod\.?|rodovia|al\.?|alameda|estr\.?|estrada)\s+", "", st_clean, flags=re.I).strip()
    uf = (state or "").strip().upper()
    city_s = (city or "").strip()
    if len(st_no_prefix) < 4 or not city_s or len(uf) != 2:
        return None

    key = f"{uf}|{norm_text(city_s)}|{norm_text(st_no_prefix)}"
    if key in cache:
        return cache[key]

    q_url = (
        "https://viacep.com.br/ws/"
        + urllib.parse.quote(uf) + "/"
        + urllib.parse.quote(city_s) + "/"
        + urllib.parse.quote(st_no_prefix) + "/json/"
    )
    ok_http, rows = http_get_json_status(q_url, timeout=6.0)
    if not ok_http:
        return None
    found = None
    if isinstance(rows, list) and rows:
        neigh_norm = norm_text(neighborhood)
        st_tokens = {t for t in norm_text(st_no_prefix).split() if len(t) > 2}
        scored: list[tuple[int, dict[str, Any]]] = []
        for r in rows:
            if not isinstance(r, dict) or not r.get("cep"):
                continue
            r_log = norm_text(r.get("logradouro"))
            r_bai = norm_text(r.get("bairro"))
            r_tokens = {t for t in r_log.split() if len(t) > 2}
            if st_tokens and not st_tokens.issubset(r_tokens):
                continue
            score = 1
            if neigh_norm and r_bai and (neigh_norm in r_bai or r_bai in neigh_norm):
                score += 5
            scored.append((score, r))
        if scored:
            scored.sort(key=lambda x: -x[0])
            top_score = scored[0][0]
            top_rows = [r for sc, r in scored if sc == top_score]
            distinct_ceps = {digits_only(r.get("cep")) for r in top_rows if len(digits_only(r.get("cep"))) == 8}
            if len(distinct_ceps) == 1:
                pick = top_rows[0]
                found = {
                    "cep": format_cep(pick["cep"]),
                    "street": pick.get("logradouro") or None,
                    "neighborhood": pick.get("bairro") or None,
                    "source": "viacep_address",
                    "ref": f"{uf}/{city_s}/{st_no_prefix}",
                }

    cache[key] = found
    return found


def geocode_nominatim(
    loc_data: dict[str, Any],
    cache: dict[str, Any],
    exact_only: bool = False,
) -> dict[str, Any] | None:
    city = str(loc_data.get("city") or "").strip()
    state = str(loc_data.get("state") or "").strip()
    name = str(loc_data.get("name") or "").strip()
    street = str(loc_data.get("street") or "").strip()
    number = str(loc_data.get("number") or "").strip()
    neighborhood = str(loc_data.get("neighborhood") or loc_data.get("district") or "").strip()
    cep_digits = digits_only(loc_data.get("cep"))

    if not street and isinstance(loc_data.get("address"), str):
        street = loc_data["address"].split(" - ")[0].strip()

    # Clean numeric part if number is e.g. "Lotes 5/6" or "105"
    num_clean = number if re.match(r"^\d+[A-Za-z]?$", number) else ""

    key = f"v2|{norm_text(name)}|{norm_text(street)}|{norm_text(num_clean or number)}|{norm_text(city)}|{state.upper()}|{cep_digits}"
    if key in cache:
        cached = cache[key]
        if cached and exact_only and cached.get("precision") != "exact":
            return None
        return cached

    queries: list[tuple[str, dict[str, str] | None]] = []
    if street and num_clean and city and state:
        if neighborhood:
            queries.append((f"{street}, {num_clean}, {neighborhood}, {city}, {state}, Brazil", None))
        queries.append((f"{street}, {num_clean}, {city}, {state}, Brazil", None))
    if name and city and state:
        queries.append((f"{name}, {city}, {state}, Brazil", None))
    if street and city and state and norm_text(street) != norm_text(city):
        if neighborhood:
            queries.append((f"{street}, {neighborhood}, {city}, {state}, Brazil", None))
        queries.append((f"{street}, {city}, {state}, Brazil", None))
    if len(cep_digits) == 8 and not cep_digits.endswith("000") and city and state:
        queries.append((
            f"cep:{cep_digits}",
            {"format": "json", "limit": "2", "countrycodes": "br", "addressdetails": "1",
             "postalcode": format_cep(cep_digits), "city": city, "state": state},
        ))

    best_exact: dict[str, Any] | None = None
    best_street: dict[str, Any] | None = None
    had_network_success = False

    for q_label, custom_params in queries:
        params = custom_params or {
            "format": "json",
            "limit": "3",
            "countrycodes": "br",
            "addressdetails": "1",
            "q": q_label,
        }
        url = "https://nominatim.openstreetmap.org/search?" + urllib.parse.urlencode(params)
        time.sleep(1.05)
        ok_http, rows = http_get_json_status(url, timeout=6.0)
        if not ok_http:
            continue
        had_network_success = True
        if not isinstance(rows, list) or not rows:
            continue
        for top in rows:
            try:
                lat, lon = float(top["lat"]), float(top["lon"])
                if not is_valid_brazil_coord(lat, lon):
                    continue
                addr_type = str(top.get("addresstype") or top.get("type") or "").lower()
                cls_type = str(top.get("class") or "").lower()
                # NEVER accept city/municipality/state centroids!
                if addr_type in CITY_CENTROID_ADDRESSTYPES or str(top.get("type") or "").lower() in CITY_CENTROID_ADDRESSTYPES:
                    continue
                addr_details = top.get("address") or {}
                ret_city = norm_text(addr_details.get("city") or addr_details.get("town") or addr_details.get("municipality") or "")
                if ret_city and city and norm_text(city) not in ret_city and ret_city not in norm_text(city):
                    # Allow neighboring RMC mismatch only if postcode matches
                    if not (len(cep_digits) == 8 and digits_only(addr_details.get("postcode")) == cep_digits):
                        continue

                is_exact = (
                    addr_type in EXACT_COORD_ADDRESSTYPES
                    or cls_type in {"leisure", "sport", "building", "amenity", "tourism"}
                    or bool(addr_details.get("house_number") and num_clean)
                )
                entry = {
                    "latitude": lat,
                    "longitude": lon,
                    "display_name": top.get("display_name"),
                    "query": q_label,
                    "addresstype": addr_type,
                    "precision": "exact" if is_exact else "street",
                    "postcode": digits_only(addr_details.get("postcode")),
                }
                if is_exact:
                    best_exact = entry
                    break
                if best_street is None and (addr_type in STREET_COORD_ADDRESSTYPES or cls_type == "highway"):
                    best_street = entry
            except (KeyError, TypeError, ValueError):
                continue
        if best_exact:
            break

    found = best_exact or best_street
    if had_network_success or found is not None:
        cache[key] = found
    if found and exact_only and found.get("precision") != "exact":
        return None
    return found


def reverse_geocode_nominatim_cep(
    lat: float,
    lon: float,
    expected_city: str,
    cache: dict[str, Any],
) -> str | None:
    if not is_valid_brazil_coord(lat, lon):
        return None
    key = f"{round(lat, 5)},{round(lon, 5)}"
    if key in cache:
        cached = cache[key]
        if isinstance(cached, dict):
            ret_city = norm_text(cached.get("city") or "")
            if expected_city and ret_city and norm_text(expected_city) not in ret_city and ret_city not in norm_text(expected_city):
                return None
            return cached.get("cep")
        return None

    url = "https://nominatim.openstreetmap.org/reverse?" + urllib.parse.urlencode(
        {"format": "json", "lat": str(lat), "lon": str(lon), "zoom": "18", "addressdetails": "1"}
    )
    time.sleep(1.05)
    ok_http, data = http_get_json_status(url, timeout=6.0)
    if not ok_http:
        return None
    cep_out = None
    ret_city = ""
    if isinstance(data, dict):
        addr = data.get("address") or {}
        ret_city = str(addr.get("city") or addr.get("town") or addr.get("municipality") or "")
        pc = digits_only(addr.get("postcode"))
        if len(pc) == 8 and not pc.endswith("000"):
            cep_out = format_cep(pc)
    cache[key] = {"cep": cep_out, "city": ret_city}
    if expected_city and ret_city and norm_text(expected_city) not in norm_text(ret_city) and norm_text(ret_city) not in norm_text(expected_city):
        return None
    return cep_out


def compose_factual_description(
    loc: dict[str, Any],
    existing_fields: list[dict[str, Any]],
    fields_to_create: list[dict[str, Any]],
) -> str | None:
    """Composes a clean factual Portuguese description strictly from verified attributes."""
    name = str(loc.get("name") or "").strip()
    if not name:
        return None
    city = str(loc.get("city") or "").strip()
    state = str(loc.get("state") or "").strip()
    neighborhood = str(loc.get("neighborhood") or loc.get("district") or "").strip()

    place_parts = []
    if neighborhood and norm_text(neighborhood) != norm_text(city):
        place_parts.append(f"no bairro {neighborhood}")
    if city and state:
        place_parts.append(f"em {city}/{state}")
    elif city:
        place_parts.append(f"em {city}")

    all_fields = [f.get("data") or {} for f in existing_fields] + fields_to_create
    active_count = len(all_fields)
    modalities = []
    for f in all_fields:
        m_label = MODALITY_PT_LABELS.get(str(f.get("type") or "").upper())
        if m_label and m_label not in modalities:
            modalities.append(m_label)

    surfaces = [
        SURFACE_PT_LABELS[s]
        for s in (loc.get("active_field_surfaces") or [])
        if s in SURFACE_PT_LABELS
    ]
    is_covered = loc.get("has_covered_field") is True
    amenities = [
        AMENITY_PT_LABELS[a]
        for a in (loc.get("amenities_normalized") or loc.get("amenities") or [])
        if a in AMENITY_PT_LABELS
    ]

    sentences = []
    if place_parts:
        sentences.append(f"{name}, localizada {' '.join(place_parts)}.")
    else:
        sentences.append(f"{name}.")

    if active_count > 0:
        q_word = "quadra" if active_count == 1 else "quadras"
        mod_txt = f" de {', '.join(modalities)}" if modalities else ""
        surf_txt = f" ({', '.join(surfaces)})" if surfaces else ""
        cov_txt = ", com estrutura coberta" if is_covered else ""
        sentences.append(f"Conta com {active_count} {q_word}{mod_txt}{surf_txt}{cov_txt}.")
    elif surfaces or is_covered:
        parts = []
        if surfaces:
            parts.append(f"piso de {', '.join(surfaces)}")
        if is_covered:
            parts.append("estrutura coberta")
        sentences.append(f"Espaço esportivo com {' e '.join(parts)}.")

    if amenities:
        sentences.append(f"Comodidades: {', '.join(amenities[:5])}.")

    by_day = loc.get("opening_hours_by_day")
    ot = str(loc.get("opening_time") or "").strip()
    ct = str(loc.get("closing_time") or "").strip()
    if isinstance(by_day, dict) and by_day:
        open_days = [v for v in by_day.values() if isinstance(v, dict) and not v.get("closed")]
        if open_days:
            o0, c0 = open_days[0].get("open"), open_days[0].get("close")
            if o0 and c0:
                sentences.append(f"Funcionamento a partir de {o0} às {c0}.")
    elif ot and ct and not (ot == "08:00" and ct == "23:59"):
        sentences.append(f"Horário de funcionamento: {ot} às {ct}.")

    desc = " ".join(sentences).strip()
    return desc if len(desc) >= 15 else None


def is_field_locked(orig: dict[str, Any], field: str) -> bool:
    if orig.get("locked") is True:
        return True
    locked_fields = orig.get("locked_fields")
    if isinstance(locked_fields, list) and field in locked_fields:
        return True
    field_locks = orig.get("field_locks")
    if isinstance(field_locks, dict) and field_locks.get(field) is True:
        return True
    return False


def _curated_venue_to_synthetic_item(v: dict[str, Any]) -> dict[str, Any]:
    end = v.get("endereco") or {}
    city = (end.get("cidade") or v.get("_resolved_city") or "").strip()
    state = (end.get("uf") or "").strip().upper()
    street = (end.get("rua") or "").strip()
    number = (end.get("numero") or "").strip()
    bairro = (end.get("bairro") or "").strip()
    cep = (end.get("cep") or "").strip()
    name = (v.get("nome") or "").strip()
    slug = re.sub(r"[^a-z0-9]+", "-", norm_text(f"{city}_{name}")).strip("-")[:72]
    addr_parts = [", ".join(p for p in (street, number) if p), bairro, f"{city} - {state}" if city and state else city]
    address = " - ".join(p for p in addr_parts if p)

    hours = parse_hours_string_to_by_day(v.get("horarios"))
    coords = v.get("coordenadas") if isinstance(v.get("coordenadas"), dict) else {}
    lat = coords.get("lat") if is_valid_brazil_coord(coords.get("lat"), coords.get("lon")) else None
    lon = coords.get("lon") if lat is not None else None

    fields: list[dict[str, Any]] = []
    qtd = v.get("qtd_quadras")
    det = v.get("detalhe_quadras") or ""
    piso = v.get("tipo_piso") or ""
    mod, _, _ = infer_modality_and_surface(f"{name} {det}", piso)
    if isinstance(qtd, int) and 1 <= qtd <= 20:
        for i in range(qtd):
            fields.append({
                "id": f"pre_field_{i + 1}",
                "data": {"name": f"Quadra {i + 1}", "type": mod, "surface": None, "is_covered": False, "is_active": True, "hourly_price": 0},
            })

    data: dict[str, Any] = {
        "name": name,
        "address": address,
        "street": street,
        "number": number,
        "neighborhood": bairro,
        "district": bairro,
        "city": city,
        "state": state,
        "cep": cep,
        "country": "Brasil",
        "owner_id": "system-venue-import",
        "is_active": True,
        "is_verified": False,
        "publication_status": "DRAFT",
        "phone": v.get("telefone") or None,
        "whatsapp": v.get("whatsapp") or None,
        "website": v.get("site") or None,
        "instagram": v.get("instagram") or None,
        "photos": v.get("fotos") or [],
        "photo_url": (v.get("fotos") or [None])[0],
        "amenities": [],
        "opening_time": hours[0] or "08:00",
        "closing_time": hours[1] or "23:59",
        "time_zone": "America/Sao_Paulo",
        "external_data": {
            "imported_by": "venue-dataset-import",
            "tipo_piso": piso or None,
            "detalhe_quadras": det or None,
            "sources": v.get("fontes") or [],
        },
    }
    if lat is not None and lon is not None:
        data["latitude"] = lat
        data["longitude"] = lon
    return {
        "id": f"curated:{slug}",
        "isCuratedPreImport": True,
        "sourceFile": v.get("_source_file"),
        "data": data,
        "fields": fields,
    }


def _match_curated_to_existing(v: dict[str, Any], locations: list[dict[str, Any]]) -> bool:
    city = norm_text((v.get("endereco") or {}).get("cidade") or v.get("_resolved_city"))
    name_norm = norm_text(v.get("nome"))
    name_toks = significant_tokens(v.get("nome"))
    v_phone = phone_canonical_digits(v.get("telefone")) or phone_canonical_digits(v.get("whatsapp"))
    coords = v.get("coordenadas") if isinstance(v.get("coordenadas"), dict) else {}
    v_lat, v_lon = coords.get("lat"), coords.get("lon")

    for item in locations:
        d = item["data"]
        if norm_text(d.get("city")) != city:
            continue
        if norm_text(d.get("name")) == name_norm:
            return True
        if len(v_phone) >= 8:
            d_ph = phone_canonical_digits(d.get("phone")) or phone_canonical_digits(d.get("whatsapp"))
            if len(d_ph) >= 8 and v_phone[-8:] == d_ph[-8:]:
                return True
        if is_valid_brazil_coord(v_lat, v_lon) and is_valid_brazil_coord(d.get("latitude"), d.get("longitude")):
            dist = haversine_meters(float(v_lat), float(v_lon), float(d["latitude"]), float(d["longitude"]))
            if dist <= 120:
                d_toks = significant_tokens(d.get("name"))
                if name_toks and d_toks and len(name_toks & d_toks) >= 1:
                    return True
    return False


def build_semantic_dedup_proposals(
    locations: list[dict[str, Any]],
    telemetry_all: dict[str, Any],
    centroid_coords: set[tuple[float, float]],
) -> list[dict[str, Any]]:
    """Detects semantic duplicate pairs safely without breaking games references."""
    by_city: dict[str, list[dict[str, Any]]] = defaultdict(list)
    for item in locations:
        d = item["data"]
        if d.get("is_active") is False or d.get("isTestData") is True:
            continue
        by_city[norm_text(d.get("city"))].append(item)

    proposals: list[dict[str, Any]] = []
    seen_pairs: set[tuple[str, str]] = set()

    for city_key, items in by_city.items():
        if not city_key:
            continue
        for i in range(len(items)):
            for j in range(i + 1, len(items)):
                a, b = items[i], items[j]
                da, db = a["data"], b["data"]
                pair_key = tuple(sorted((a["id"], b["id"])))
                if pair_key in seen_pairs:
                    continue

                reasons: list[str] = []
                ta, tb = significant_tokens(da.get("name")), significant_tokens(db.get("name"))
                name_sim = (len(ta & tb) / len(ta | tb)) if (ta and tb) else 0.0
                name_contain = (len(ta & tb) / min(len(ta), len(tb))) if (ta and tb) else 0.0
                if norm_text(da.get("name")) == norm_text(db.get("name")):
                    reasons.append("exact_name")
                elif name_sim >= 0.65 or (name_contain >= 0.99 and len(ta & tb) >= 2):
                    reasons.append(f"semantic_name_sim:{max(name_sim, name_contain):.2f}")
                elif len(ta & tb) >= 1:
                    reasons.append("shared_name_token")

                sa = norm_text(re.sub(r"^(?:r|rua|av|avenida|tv|travessa)\.?\s+", "", str(da.get("street") or ""), flags=re.I))
                sb = norm_text(re.sub(r"^(?:r|rua|av|avenida|tv|travessa)\.?\s+", "", str(db.get("street") or ""), flags=re.I))
                sa_toks = {t for t in sa.split() if len(t) > 2}
                sb_toks = {t for t in sb.split() if len(t) > 2}
                na, nb = str(da.get("number") or "").strip().lower(), str(db.get("number") or "").strip().lower()
                cepa, cepb = digits_only(da.get("cep")), digits_only(db.get("cep"))
                if sa and sb and sa == sb and ((na and na == nb) or (not na and not nb)):
                    reasons.append("same_street_number")
                elif sa_toks and sb_toks and len(sa_toks & sb_toks) >= 2 and na and na == nb and cepa and cepa == cepb:
                    reasons.append("same_street_number_cep")

                pha = phone_canonical_digits(da.get("phone")) or phone_canonical_digits(da.get("whatsapp"))
                phb = phone_canonical_digits(db.get("phone")) or phone_canonical_digits(db.get("whatsapp"))
                if len(pha) >= 8 and len(phb) >= 8 and pha[-8:] == phb[-8:]:
                    reasons.append("same_phone")

                wa, wb = norm_text(da.get("website")), norm_text(db.get("website"))
                if wa and wb and wa == wb:
                    reasons.append("same_website")

                # Require exact/semantic name + street/phone/website OR shared name token + exact same street+number+CEP
                strong_match = (
                    (len(reasons) >= 2 and any(r.startswith(("exact_name", "semantic_name_sim")) for r in reasons))
                    or ("shared_name_token" in reasons and "same_street_number_cep" in reasons)
                )
                if not strong_match:
                    continue

                seen_pairs.add(pair_key)

                def _rank(item: dict[str, Any]) -> tuple[int, int, int, int]:
                    d = item["data"]
                    g_cnt = int(d.get("games_count") or (telemetry_all.get(item["id"]) or {}).get("gamesCount") or 0)
                    ver = 1 if d.get("is_verified") is True else 0
                    score = int(d.get("profile_completeness_score") or 0)
                    has_cep = 1 if len(digits_only(d.get("cep"))) == 8 else 0
                    return (g_cnt, ver, score, has_cep)

                keeper, dup = (a, b) if _rank(a) >= _rank(b) else (b, a)
                dup_games = int(dup["data"].get("games_count") or (telemetry_all.get(dup["id"]) or {}).get("gamesCount") or 0)
                if dup_games > 0 or dup["data"].get("is_verified") is True:
                    continue

                proposals.append({
                    "duplicateLocationId": dup["id"],
                    "duplicateName": dup["data"].get("name"),
                    "canonicalLocationId": keeper["id"],
                    "canonicalName": keeper["data"].get("name"),
                    "city": keeper["data"].get("city"),
                    "state": keeper["data"].get("state"),
                    "gamesCountOnDuplicate": dup_games,
                    "reasons": reasons,
                    "proposedPatch": {
                        "is_active": False,
                        "publication_status": "SUSPENDED",
                        "operational_status": "DUPLICATE",
                    },
                })
    return proposals


def run_enrichment(
    snapshot_path: str,
    telemetry_path: str,
    repo_root: str,
    cache_dir: str,
    skip_network: bool = False,
    max_nominatim: int = 120,
    include_curated_unimported: bool = False,
) -> tuple[dict[str, Any], str]:
    with open(snapshot_path, "r", encoding="utf-8") as f:
        locations: list[dict[str, Any]] = json.load(f)
    if os.path.exists(telemetry_path):
        with open(telemetry_path, "r", encoding="utf-8") as f:
            telemetry_all = json.load(f).get("byLocation", {})
    else:
        telemetry_all = {}

    curated_by_cn, curated_by_phone, all_curated = load_curated_datasets(repo_root)
    osm_by_city = load_osm_candidates(repo_root)

    if include_curated_unimported:
        existing_snapshot = list(locations)
        for v in all_curated:
            if not _match_curated_to_existing(v, existing_snapshot):
                locations.append(_curated_venue_to_synthetic_item(v))

    maps_by_id: dict[str, dict[str, Any]] = {}
    maps_path = os.path.join(repo_root, "scripts/data/enrichment/maps-evidence-r9.jsonl")
    if os.path.exists(maps_path):
        with open(maps_path, "r", encoding="utf-8") as f:
            for line in f:
                if not line.strip():
                    continue
                j = json.loads(line)
                if "err" not in j and j.get("id"):
                    maps_by_id[j["id"]] = j

    cep_cache_path = os.path.join(cache_dir, "cep_cache.json")
    awesome_cep_cache_path = os.path.join(cache_dir, "awesomeapi_cep_cache.json")
    web_cache_path = os.path.join(cache_dir, "website_cache_v2.json")
    nom_cache_path = os.path.join(cache_dir, "nominatim_cache_v2.json")
    nom_rev_cache_path = os.path.join(cache_dir, "nominatim_reverse_cache.json")
    viacep_search_cache_path = os.path.join(cache_dir, "viacep_search_cache.json")
    img_cache_path = os.path.join(cache_dir, "image_verify_cache.json")
    overpass_cache_path = os.path.join(cache_dir, "overpass_tags_cache.json")

    cep_cache = load_cache(cep_cache_path)
    awesome_cep_cache = load_cache(awesome_cep_cache_path)
    web_cache = load_cache(web_cache_path)
    nom_cache = load_cache(nom_cache_path)
    nom_rev_cache = load_cache(nom_rev_cache_path)
    viacep_search_cache = load_cache(viacep_search_cache_path)
    img_cache = load_cache(img_cache_path)
    overpass_cache = load_cache(overpass_cache_path)

    # Identify existing coordinate centroid clusters in snapshot (docs sharing exact lat/lon)
    coord_clusters: dict[tuple[float, float], list[str]] = defaultdict(list)
    for item in locations:
        d = item["data"]
        if is_valid_brazil_coord(d.get("latitude"), d.get("longitude")):
            coord_clusters[(round(float(d["latitude"]), 5), round(float(d["longitude"]), 5))].append(item["id"])
    centroid_coords = {k for k, ids in coord_clusters.items() if len(ids) >= 2}

    # Pre-match OSM candidates & pre-warm CEP, Overpass, Websites, and candidate Images
    matched_osm_by_id: dict[str, dict[str, Any]] = {}
    osm_refs_needed: list[tuple[str, int]] = []
    for item in locations:
        osm = match_osm_candidate(item["data"], osm_by_city)
        if osm:
            matched_osm_by_id[item["id"]] = osm
            osm_meta = osm.get("osm") or {}
            if isinstance(osm_meta.get("type"), str) and isinstance(osm_meta.get("id"), int):
                osm_refs_needed.append((osm_meta["type"], osm_meta["id"]))

    if not skip_network:
        if osm_refs_needed:
            fetch_overpass_tags_batch(osm_refs_needed, overpass_cache)

        ceps_needed = set()
        urls_needed = set()
        for item in locations:
            d = item["data"]
            c = digits_only(d.get("cep"))
            if len(c) == 8 and c not in cep_cache:
                ceps_needed.add(c)
            ds = curated_by_cn.get((norm_text(d.get("city")), norm_text(d.get("name"))))
            if ds:
                ds_cep = digits_only((ds.get("endereco") or {}).get("cep"))
                if len(ds_cep) == 8 and ds_cep not in cep_cache:
                    ceps_needed.add(ds_cep)
            for w_cand in (d.get("website"), (ds or {}).get("site"), (matched_osm_by_id.get(item["id"]) or {}).get("site")):
                if isinstance(w_cand, str) and w_cand.startswith(("http://", "https://")) and not _has_url_host(
                    w_cand, "google.com", "google.com.br", "maps.google.com", "goo.gl", "instagram.com", "facebook.com", "wa.me"
                ):
                    if w_cand not in web_cache:
                        urls_needed.add(w_cand)

        with ThreadPoolExecutor(max_workers=8) as pool:
            futs = [pool.submit(fetch_cep_info, c, cep_cache) for c in sorted(ceps_needed)]
            for _ in as_completed(futs):
                pass

        awesome_ceps_needed = [
            c for c in sorted(ceps_needed)
            if not c.endswith("000") and c not in awesome_cep_cache
        ]
        if awesome_ceps_needed:
            with ThreadPoolExecutor(max_workers=8) as pool:
                futs = [pool.submit(fetch_awesomeapi_cep, c, awesome_cep_cache) for c in awesome_ceps_needed]
                for _ in as_completed(futs):
                    pass

        def _scrape_url(u: str) -> None:
            html_doc = http_get_text(u, timeout=5.0)
            web_cache[u] = extract_website_signals(html_doc, u) if html_doc else {}

        with ThreadPoolExecutor(max_workers=8) as pool:
            futs = [pool.submit(_scrape_url, u) for u in sorted(urls_needed)]
            for _ in as_completed(futs):
                pass

    city_centroid_ceps = detect_city_centroid_cep_coords(cep_cache)
    awesome_centroid_ceps = detect_city_centroid_cep_coords(awesome_cep_cache)

    # Pre-warm image verification concurrently when network allowed
    if not skip_network:
        imgs_to_verify: set[str] = set()
        for item in locations:
            d = item["data"]
            raw_pu = d.get("photo_url")
            if isinstance(raw_pu, dict) and isinstance(raw_pu.get("url"), str):
                imgs_to_verify.add(raw_pu["url"])
            for p in (d.get("photos") or []):
                if isinstance(p, dict) and isinstance(p.get("url"), str):
                    imgs_to_verify.add(p["url"])
                elif isinstance(p, str):
                    imgs_to_verify.add(p)
            for w_cand in (d.get("website"), (matched_osm_by_id.get(item["id"]) or {}).get("site")):
                if isinstance(w_cand, str) and w_cand in web_cache:
                    for cand in web_cache[w_cand].get("photo_candidates", [])[:4]:
                        imgs_to_verify.add(cand["url"])
            ds = curated_by_cn.get((norm_text(d.get("city")), norm_text(d.get("name"))))
            if ds:
                for p in (ds.get("fotos") or []):
                    if isinstance(p, dict) and isinstance(p.get("url"), str):
                        imgs_to_verify.add(p["url"])
                    elif isinstance(p, str):
                        imgs_to_verify.add(p)
        to_check = [u for u in sorted(imgs_to_verify) if is_candidate_image_url_clean(u) and u not in img_cache]
        if to_check:
            with ThreadPoolExecutor(max_workers=8) as pool:
                futs = [pool.submit(verify_image_url, u, img_cache, False) for u in to_check]
                for _ in as_completed(futs):
                    pass

    enriched_at = datetime.now(timezone.utc).isoformat()
    before_gaps: dict[str, int] = {}
    after_gaps: dict[str, int] = {}
    source_hits: dict[str, int] = {}
    conflicts: list[dict[str, Any]] = []
    plans: list[dict[str, Any]] = []
    nom_requests_made = 0
    coords_repaired = 0
    photos_verified_count = 0

    def is_empty_val(d: dict[str, Any], k: str) -> bool:
        val = d.get(k)
        if val is None:
            return True
        if isinstance(val, str):
            return not val.strip()
        if isinstance(val, list):
            if k == "photos":
                return not any(isinstance(x, str) and x.strip() for x in val)
            return len(val) == 0
        if isinstance(val, dict):
            # Legacy dict in photo_url is considered malformed/missing string URL
            if k == "photo_url":
                return True
            return len(val) == 0
        return False

    def count_gaps(loc: dict[str, Any], fields_count: int, bucket: dict[str, int]) -> None:
        gap_keys = [
            "cep", "phone", "whatsapp", "instagram", "website", "description",
            "latitude", "longitude", "time_zone", "opening_hours_by_day",
            "rain_policy", "amenities", "photo_url", "photo_categories",
            "active_field_surfaces", "profile_completeness_score",
        ]
        for gk in gap_keys:
            if is_empty_val(loc, gk):
                bucket[gk] = bucket.get(gk, 0) + 1
        if fields_count == 0:
            bucket["zero_fields"] = bucket.get("zero_fields", 0) + 1

    for item in locations:
        loc_id = item["id"]
        orig = dict(item["data"])
        fields = item.get("fields", [])
        orig_fields_count = len(fields)
        has_priced_field = any(
            isinstance((f.get("data") or {}).get("hourly_price"), (int, float))
            and (f.get("data") or {})["hourly_price"] > 0
            for f in fields
        )
        count_gaps(orig, orig_fields_count, before_gaps)

        merged = dict(orig)
        patch: dict[str, Any] = {}
        provenance: dict[str, Any] = dict((orig.get("external_data") or {}).get("field_provenance") or {})
        fields_to_create: list[dict[str, Any]] = []
        field_patches: list[dict[str, Any]] = []
        coord_upgraded = False

        def set_if_missing(
            field: str,
            value: Any,
            source: str,
            url_or_id: str,
            quote: str | None = None,
            extra_prov: dict[str, Any] | None = None,
            allow_override: bool = False,
        ) -> bool:
            if value is None or (isinstance(value, str) and not value.strip()) or (isinstance(value, (list, dict)) and len(value) == 0):
                return False
            if is_field_locked(orig, field):
                return False

            # Normalize phone/whatsapp values before writing or comparing
            if field in {"phone", "whatsapp"} and isinstance(value, str):
                norm_ph = normalize_br_phone(value)
                if not norm_ph:
                    return False
                value = norm_ph["display"]

            if not allow_override and not is_empty_val(merged, field):
                if field in {"phone", "cep"}:
                    existing_dg = phone_canonical_digits(merged[field]) if field == "phone" else digits_only(merged[field])
                    cand_dg = phone_canonical_digits(value) if field == "phone" else digits_only(value)
                    if existing_dg != cand_dg:
                        if field == "phone":
                            norm_cand = normalize_br_phone(value)
                            norm_exist = normalize_br_phone(merged[field])
                            # Already recorded as whatsapp -> not an unresolved conflict
                            if cand_dg and cand_dg == phone_canonical_digits(merged.get("whatsapp")):
                                return False
                            # Landline vs mobile conflict -> promote mobile to whatsapp cleanly!
                            if norm_cand and norm_cand["is_mobile"] and is_empty_val(merged, "whatsapp") and not is_field_locked(orig, "whatsapp"):
                                if set_if_missing("whatsapp", norm_cand["display"], source, url_or_id, quote or "celular confirmado por fonte externa"):
                                    if norm_exist and not norm_exist["is_mobile"]:
                                        return False
                        conflicts.append({
                            "location_id": loc_id,
                            "name": orig.get("name"),
                            "field": field,
                            "existing": merged[field],
                            "candidate": value,
                            "source": source,
                        })
                return False

            merged[field] = value
            patch[field] = value
            prov_entry = {
                "source": source,
                "ref": url_or_id,
                "quote": quote,
                "enriched_at": enriched_at,
            }
            if extra_prov:
                prov_entry.update(extra_prov)
            provenance[field] = prov_entry
            source_hits[source] = source_hits.get(source, 0) + 1
            return True

        # Match curated dataset & maps R9 & OSM & Website & Telemetry
        ds = curated_by_cn.get((norm_text(orig.get("city")), norm_text(orig.get("name"))))
        if not ds:
            ph = phone_canonical_digits(orig.get("phone")) or phone_canonical_digits(orig.get("whatsapp"))
            if len(ph) >= 8:
                ds = curated_by_phone.get(ph[-8:])
        osm = matched_osm_by_id.get(loc_id)
        osm_ov: dict[str, Any] = {}
        if osm and isinstance((osm.get("osm") or {}).get("type"), str) and isinstance((osm.get("osm") or {}).get("id"), int):
            osm_ov = overpass_cache.get(f"{osm['osm']['type']}/{osm['osm']['id']}", {}) or {}
        maps_row = maps_by_id.get(loc_id)
        tele = telemetry_all.get(loc_id)

        # 1) Curated dataset
        if ds:
            ds_ref = (ds.get("fontes") or [{}])[0].get("url", "curated-dataset")
            ds_end = ds.get("endereco") or {}
            set_if_missing("cep", format_cep(ds_end.get("cep") or "") or None, "curated_dataset", ds_ref)
            set_if_missing("street", ds_end.get("rua"), "curated_dataset", ds_ref)
            set_if_missing("neighborhood", ds_end.get("bairro"), "curated_dataset", ds_ref)
            set_if_missing("district", ds_end.get("bairro"), "curated_dataset", ds_ref)
            set_if_missing("phone", ds.get("telefone"), "curated_dataset", ds_ref)
            set_if_missing("whatsapp", ds.get("whatsapp"), "curated_dataset", ds_ref)
            set_if_missing("instagram", ds.get("instagram"), "curated_dataset", ds_ref)
            ds_site = ds.get("site") or ""
            ds_ig = _extract_instagram_handle_from_url(ds_site)
            if ds_ig:
                set_if_missing("instagram", ds_ig, "curated_dataset", ds_ref)
            elif ds_site:
                set_if_missing("website", ds_site, "curated_dataset", ds_ref)
            o_t, c_t, by_day = parse_hours_string_to_by_day(ds.get("horarios"))
            if by_day:
                set_if_missing("opening_hours_by_day", by_day, "curated_dataset", ds_ref)
                if orig.get("opening_time") == "08:00" and orig.get("closing_time") == "23:59" and o_t and c_t and not is_field_locked(orig, "opening_time"):
                    patch["opening_time"] = o_t
                    patch["closing_time"] = c_t
                    merged["opening_time"] = o_t
                    merged["closing_time"] = c_t

        # 2) OSM local candidate + Overpass raw tags
        if osm:
            osm_ref = (osm.get("fontes") or [{}])[0].get("url", "osm-local")
            osm_end = osm.get("endereco") or {}
            set_if_missing("street", osm_end.get("rua"), "osm_local", osm_ref)
            set_if_missing("neighborhood", osm_end.get("bairro"), "osm_local", osm_ref)
            set_if_missing("cep", format_cep(osm_end.get("cep") or "") or None, "osm_local", osm_ref)
            set_if_missing("phone", osm.get("telefone"), "osm_local", osm_ref)
            set_if_missing("whatsapp", osm.get("whatsapp"), "osm_local", osm_ref)
            set_if_missing("instagram", osm.get("instagram"), "osm_local", osm_ref)
            osm_site = str(osm.get("site") or "").strip()
            osm_ig = _extract_instagram_handle_from_url(osm_site)
            if osm_ig:
                set_if_missing("instagram", osm_ig, "osm_local", osm_ref)
            elif osm_site:
                set_if_missing("website", osm_site, "osm_local", osm_ref)
            o_t, c_t, by_day = parse_hours_string_to_by_day(osm.get("horarios"))
            if by_day:
                set_if_missing("opening_hours_by_day", by_day, "osm_local", osm_ref)

        ov_tags = osm_ov.get("tags") or {}
        if ov_tags:
            ov_ref = f"osm:{osm['osm']['type']}/{osm['osm']['id']}" if osm else "osm_overpass"
            set_if_missing("cep", format_cep(ov_tags.get("addr:postcode") or "") or None, "osm_overpass", ov_ref)
            set_if_missing("street", ov_tags.get("addr:street"), "osm_overpass", ov_ref)
            set_if_missing("phone", ov_tags.get("contact:phone") or ov_tags.get("phone"), "osm_overpass", ov_ref)
            set_if_missing("whatsapp", ov_tags.get("contact:whatsapp"), "osm_overpass", ov_ref)
            if ov_tags.get("contact:instagram"):
                ig = str(ov_tags["contact:instagram"]).strip()
                ig_from_url = _extract_instagram_handle_from_url(ig)
                set_if_missing("instagram", ig_from_url or f"@{ig.lstrip('@')}", "osm_overpass", ov_ref)
            ov_web = ov_tags.get("website") or ov_tags.get("contact:website")
            if isinstance(ov_web, str) and ov_web.startswith(("http://", "https://")):
                set_if_missing("website", ov_web, "osm_overpass", ov_ref)
            if ov_tags.get("opening_hours"):
                o_t, c_t, by_day = parse_hours_string_to_by_day(ov_tags["opening_hours"])
                if by_day:
                    set_if_missing("opening_hours_by_day", by_day, "osm_overpass", ov_ref, f"OSM opening_hours={ov_tags['opening_hours']}")
            if ov_tags.get("covered") == "yes" or ov_tags.get("indoor") == "yes":
                set_if_missing("rain_policy", "COVERED", "osm_overpass", ov_ref, f"OSM tag covered/indoor=yes")

        # 3) CEP lookup (ViaCEP / BrasilAPI v2) + ViaCEP address search + UF -> time_zone
        cep_digits = digits_only(merged.get("cep"))
        if len(cep_digits) != 8 and not skip_network:
            v_addr = search_viacep_by_address(
                str(merged.get("street") or merged.get("address") or ""),
                str(merged.get("city") or ""),
                str(merged.get("state") or ""),
                str(merged.get("neighborhood") or merged.get("district") or ""),
                viacep_search_cache,
            )
            if v_addr and v_addr.get("cep"):
                if set_if_missing("cep", v_addr["cep"], "viacep_address", v_addr["ref"], f"ViaCEP rua/cidade: {v_addr['cep']}"):
                    cep_digits = digits_only(v_addr["cep"])
                    set_if_missing("neighborhood", v_addr.get("neighborhood"), "viacep_address", v_addr["ref"])
                    set_if_missing("district", v_addr.get("neighborhood"), "viacep_address", v_addr["ref"])

        cep_info = cep_cache.get(cep_digits) if len(cep_digits) == 8 else None
        if cep_info:
            src_name = cep_info["source"]
            set_if_missing("street", cep_info.get("street"), src_name, f"cep:{cep_digits}")
            set_if_missing("neighborhood", cep_info.get("neighborhood"), src_name, f"cep:{cep_digits}")
            set_if_missing("district", cep_info.get("neighborhood"), src_name, f"cep:{cep_digits}")
            set_if_missing("city", cep_info.get("city"), src_name, f"cep:{cep_digits}")
            set_if_missing("state", cep_info.get("state"), src_name, f"cep:{cep_digits}")

        tz = infer_timezone_from_uf(merged.get("state"))
        if tz:
            wrong_default_tz = (
                tz != "America/Sao_Paulo"
                and merged.get("time_zone") == "America/Sao_Paulo"
                and orig.get("owner_id") == "system-venue-import"
                and orig.get("is_verified") is not True
            )
            set_if_missing("time_zone", tz, "uf_timezone_map", str(merged.get("state")), allow_override=wrong_default_tz)

        # 4) Google Maps R9 evidence (validated city match)
        if maps_row:
            addr = (maps_row.get("addr") or "").replace("Endereço:", "").strip()
            if norm_text(merged.get("city")) in norm_text(addr):
                maps_ref = "maps-evidence-r9:" + loc_id
                ph = (maps_row.get("phone") or "").replace("Telefone:", "").strip()
                set_if_missing("phone", ph, "maps_r9", maps_ref)
                web = maps_row.get("web") or ""
                web_ig = _extract_instagram_handle_from_url(web)
                if web_ig:
                    set_if_missing("instagram", web_ig, "maps_r9", maps_ref)
                elif web and not _has_url_host(web, "google.com", "google.com.br", "maps.google.com", "goo.gl"):
                    set_if_missing(
                        "website",
                        web.split("?")[0] if _has_url_host(web, "facebook.com", "fb.com") else web,
                        "maps_r9",
                        maps_ref,
                    )
                st_map = {"PERM": "PERMANENTLY_CLOSED", "TEMP": "TEMPORARILY_CLOSED"}.get(maps_row.get("closed") or "")
                if st_map:
                    set_if_missing("operational_status", st_map, "maps_r9", maps_ref)

        # 5) Official website extractor signals
        web_sig = web_cache.get(merged.get("website") or "", {}) or {}
        if web_sig:
            w_url = web_sig.get("source_url", str(merged.get("website") or ""))
            ev = web_sig.get("evidence", {})
            set_if_missing("phone", web_sig.get("phone"), "official_website", w_url, ev.get("phone"))
            set_if_missing("whatsapp", web_sig.get("whatsapp"), "official_website", w_url, ev.get("whatsapp"))
            set_if_missing("instagram", web_sig.get("instagram"), "official_website", w_url, ev.get("instagram"))
            set_if_missing("description", web_sig.get("description"), "official_website", w_url)
            if isinstance(web_sig.get("opening_hours_by_day"), dict):
                set_if_missing("opening_hours_by_day", web_sig["opening_hours_by_day"], "official_website", w_url, ev.get("hours"))
            elif web_sig.get("raw_hours"):
                o_t, c_t, by_day = parse_hours_string_to_by_day(web_sig["raw_hours"])
                set_if_missing("opening_hours_by_day", by_day, "official_website", w_url, ev.get("hours"))
            set_if_missing("rain_policy", web_sig.get("rain_policy"), "official_website", w_url, ev.get("rain_policy"))

        # 6) Geolocation resolution (missing coords OR upgrading R10 low-precision centroids)
        lat_prov = provenance.get("latitude") or {}
        existing_coord_key = (
            (round(float(orig["latitude"]), 5), round(float(orig["longitude"]), 5))
            if is_valid_brazil_coord(orig.get("latitude"), orig.get("longitude"))
            else None
        )
        has_valid_geo = is_valid_brazil_coord(merged.get("latitude"), merged.get("longitude"))
        is_r10_low_precision = (
            has_valid_geo
            and not is_field_locked(orig, "latitude")
            and not is_field_locked(orig, "longitude")
            and (
                lat_prov.get("source") == "brasilapi_cep_v2"
                or (lat_prov.get("source") == "osm_nominatim" and lat_prov.get("precision") != "exact")
                or (existing_coord_key in centroid_coords and lat_prov.get("source") in {"brasilapi_cep_v2", "osm_nominatim"})
            )
        )

        def _try_upgrade_or_set_coord(
            new_lat: float,
            new_lon: float,
            src: str,
            ref: str,
            precision: str,
            quote: str | None = None,
        ) -> bool:
            nonlocal coord_upgraded, coords_repaired
            if not is_valid_brazil_coord(new_lat, new_lon):
                return False
            if not has_valid_geo:
                ok_lat = set_if_missing("latitude", new_lat, src, ref, quote, {"precision": precision})
                ok_lon = set_if_missing("longitude", new_lon, src, ref, quote, {"precision": precision})
                return ok_lat or ok_lon
            if is_r10_low_precision and precision == "exact":
                dist = haversine_meters(float(orig["latitude"]), float(orig["longitude"]), new_lat, new_lon)
                if dist > 40:
                    ok_lat = set_if_missing("latitude", new_lat, src, ref, quote, {"precision": precision, "upgraded_from": lat_prov.get("source")}, allow_override=True)
                    ok_lon = set_if_missing("longitude", new_lon, src, ref, quote, {"precision": precision, "upgraded_from": lat_prov.get("source")}, allow_override=True)
                    if ok_lat or ok_lon:
                        coord_upgraded = True
                        coords_repaired += 1
                        return True
            return False

        coord_set = False
        # 6a) Official website JSON-LD geo
        if web_sig.get("latitude") and web_sig.get("longitude"):
            coord_set = _try_upgrade_or_set_coord(
                float(web_sig["latitude"]), float(web_sig["longitude"]),
                "official_website", web_sig.get("source_url", ""), "exact",
                (web_sig.get("evidence") or {}).get("geolocation"),
            )
        # 6b) OSM Overpass / OSM local polygon/way/node coords
        if not coord_set and osm_ov.get("lat") is not None and osm_ov.get("lon") is not None:
            coord_set = _try_upgrade_or_set_coord(
                float(osm_ov["lat"]), float(osm_ov["lon"]),
                "osm_overpass", f"osm:{osm['osm']['type']}/{osm['osm']['id']}" if osm else "osm_overpass", "exact",
            )
        if not coord_set and osm:
            coords = osm.get("coordenadas") or {}
            if coords.get("lat") and coords.get("lon"):
                osm_ref = (osm.get("fontes") or [{}])[0].get("url", "osm-local")
                coord_set = _try_upgrade_or_set_coord(float(coords["lat"]), float(coords["lon"]), "osm_local", osm_ref, "exact")
        # 6c) Curated dataset coordinates
        if not coord_set and ds and isinstance(ds.get("coordenadas"), dict):
            dc = ds["coordenadas"]
            if dc.get("lat") and dc.get("lon"):
                ds_ref = (ds.get("fontes") or [{}])[0].get("url", "curated-dataset")
                coord_set = _try_upgrade_or_set_coord(float(dc["lat"]), float(dc["lon"]), "curated_dataset", ds_ref, "exact")

        # 6d) AwesomeAPI street-accurate CEP coordinates (when non-000 CEP + matching city + non-centroid)
        awesome_info = awesome_cep_cache.get(cep_digits) if len(cep_digits) == 8 else None
        if not skip_network and not awesome_info and len(cep_digits) == 8 and not cep_digits.endswith("000"):
            awesome_info = fetch_awesomeapi_cep(cep_digits, awesome_cep_cache)
        if not coord_set and awesome_info and (not has_valid_geo or is_r10_low_precision):
            a_lat, a_lon = awesome_info.get("latitude"), awesome_info.get("longitude")
            a_city = norm_text(awesome_info.get("city"))
            m_city = norm_text(merged.get("city"))
            if is_valid_brazil_coord(a_lat, a_lon) and (not m_city or not a_city or m_city in a_city or a_city in m_city):
                c_key = (a_city, round(float(a_lat), 4), round(float(a_lon), 4))
                if c_key not in awesome_centroid_ceps:
                    coord_set = _try_upgrade_or_set_coord(
                        float(a_lat),
                        float(a_lon),
                        "awesomeapi_cep",
                        f"cep:{cep_digits}",
                        "exact",
                        f"AwesomeAPI CEP {format_cep(cep_digits)}: {awesome_info.get('street')}",
                    )

        # 6e) Nominatim forward geocode (missing OR exact_only upgrade for R10 centroids)
        if not skip_network and not coord_set and (not has_valid_geo or is_r10_low_precision) and nom_requests_made < max_nominatim:
            need_exact_only = is_r10_low_precision
            nom_res = geocode_nominatim(merged, nom_cache, exact_only=need_exact_only)
            nom_requests_made += 1
            if nom_res:
                coord_set = _try_upgrade_or_set_coord(
                    nom_res["latitude"], nom_res["longitude"],
                    "osm_nominatim", nom_res.get("query", "nominatim"), nom_res.get("precision", "street"),
                )
                if nom_res.get("postcode") and is_empty_val(merged, "cep"):
                    set_if_missing("cep", format_cep(nom_res["postcode"]), "osm_nominatim", nom_res.get("query", "nominatim"))

        # 6f) BrasilAPI CEP coords ONLY as last resort when NOT a city-centroid CEP
        if not has_valid_geo and not coord_set and cep_info and cep_info.get("latitude") is not None and cep_info.get("longitude") is not None:
            b_lat, b_lon = float(cep_info["latitude"]), float(cep_info["longitude"])
            c_key = (norm_text(cep_info.get("city")), round(b_lat, 4), round(b_lon, 4))
            if not cep_digits.endswith("000") and cep_info.get("street") and c_key not in city_centroid_ceps:
                _try_upgrade_or_set_coord(b_lat, b_lon, cep_info["source"], f"cep:{cep_digits}", "cep_street")

        # 6g) Reverse-geocode CEP when coordinates exist (and are not a city centroid) and CEP is still missing
        if not skip_network and is_empty_val(merged, "cep") and is_valid_brazil_coord(merged.get("latitude"), merged.get("longitude")):
            cur_coord_key = (round(float(merged["latitude"]), 5), round(float(merged["longitude"]), 5))
            if cur_coord_key not in centroid_coords or coord_upgraded:
                rev_cep = reverse_geocode_nominatim_cep(
                    float(merged["latitude"]),
                    float(merged["longitude"]),
                    str(merged.get("city") or ""),
                    nom_rev_cache,
                )
                if rev_cep:
                    set_if_missing("cep", rev_cep, "osm_nominatim_reverse", f"{cur_coord_key[0]},{cur_coord_key[1]}")

        # 7) Extract verified amenities, rain_policy & surfaces from existing curated/external/review texts
        ext = merged.get("external_data") or {}
        text_blobs = [
            ("external_data.detalhe_quadras", ext.get("detalhe_quadras") or ""),
            ("external_data.tipo_piso", ext.get("tipo_piso") or ""),
            ("curated_dataset", (ds or {}).get("detalhe_quadras") or ""),
            ("description", merged.get("description") or ""),
        ]
        if tele and isinstance(tele.get("reviewComments"), list):
            for idx_rc, rc in enumerate(tele["reviewComments"][:10]):
                if isinstance(rc, str) and rc.strip():
                    text_blobs.append((f"telemetry_review:{idx_rc}", rc))

        collected_amenities: set[str] = set()
        for existing_a in (merged.get("amenities") or []):
            na = normalize_amenity_key(existing_a)
            if na:
                collected_amenities.add(na)
        if web_sig.get("amenities"):
            collected_amenities.update(web_sig["amenities"])
        amenity_quotes: list[str] = []
        if (web_sig.get("evidence") or {}).get("amenities"):
            amenity_quotes.append(web_sig["evidence"]["amenities"])

        curated_surfaces: list[str] = []
        web_surfaces: list[str] = list(web_sig.get("surfaces") or [])
        for blob_src, blob_txt in text_blobs:
            if not isinstance(blob_txt, str) or not blob_txt.strip():
                continue
            is_curated_field_blob = blob_src in ("external_data.detalhe_quadras", "external_data.tipo_piso", "curated_dataset")
            tsig = extract_text_signals(blob_txt, strict_court_context=not is_curated_field_blob)
            if tsig.get("amenities"):
                collected_amenities.update(tsig["amenities"])
                if tsig["evidence"].get("amenities"):
                    amenity_quotes.append(f"{blob_src}: {tsig['evidence']['amenities']}")
            if tsig.get("rain_policy") and is_empty_val(merged, "rain_policy"):
                set_if_missing(
                    "rain_policy",
                    tsig["rain_policy"],
                    "curated_evidence" if is_curated_field_blob else blob_src,
                    loc_id,
                    tsig["evidence"].get("rain_policy"),
                )
            for s in tsig.get("surfaces", []):
                if is_curated_field_blob:
                    if s not in curated_surfaces:
                        curated_surfaces.append(s)
                else:
                    if s not in web_surfaces:
                        web_surfaces.append(s)
        extra_surfaces = curated_surfaces or web_surfaces

        if collected_amenities:
            sorted_amenities = sorted(collected_amenities)
            if is_empty_val(merged, "amenities"):
                set_if_missing(
                    "amenities",
                    sorted_amenities,
                    "official_website" if web_sig.get("amenities") else "curated_evidence",
                    str(merged.get("website") or loc_id),
                    " | ".join(amenity_quotes[:2])[:220] if amenity_quotes else None,
                )
            if merged.get("amenities_normalized") != sorted_amenities and not is_field_locked(orig, "amenities_normalized"):
                patch["amenities_normalized"] = sorted_amenities
                merged["amenities_normalized"] = sorted_amenities

        # 8) Fallback opening_hours_by_day from explicit non-default venue hours
        if is_empty_val(merged, "opening_hours_by_day"):
            ot = str(merged.get("opening_time") or "").strip()
            ct = str(merged.get("closing_time") or "").strip()
            days = merged.get("operating_days") or []
            if re.match(r"^([01]\d|2[0-3]):[0-5]\d$", ot) and re.match(r"^([01]\d|2[0-3]):[0-5]\d$", ct):
                if not (ot == "08:00" and ct == "23:59"):
                    day_nums = set(int(x) for x in days if isinstance(x, int))
                    by_day_derived = {
                        WEEKDAY_KEYS[idx]: {
                            "open": ot,
                            "close": ct,
                            "closed": bool(day_nums and (idx + 1) not in day_nums and not (idx == 6 and 0 in day_nums)),
                        }
                        for idx in range(7)
                    }
                    set_if_missing("opening_hours_by_day", by_day_derived, "venue_schedule_normalized", loc_id)

        # 9) Internal telemetry
        if tele:
            if tele.get("gpsCheckinReliability") is not None:
                set_if_missing("gps_checkin_reliability", tele["gpsCheckinReliability"], "futeba_telemetry", loc_id)
                set_if_missing("recommended_checkin_method", tele.get("recommendedCheckinMethod"), "futeba_telemetry", loc_id)
            for rk, tk in (
                ("rating_pitch", "ratingPitch"),
                ("rating_lighting", "ratingLighting"),
                ("rating_facilities", "ratingFacilities"),
                ("rating_service", "ratingService"),
            ):
                if tele.get(tk) is not None:
                    set_if_missing(rk, tele[tk], "futeba_telemetry", loc_id)

        # 10) Real photo_url + photos + photo_categories verification
        verified_photos: list[dict[str, str]] = []
        existing_photo_urls: list[str] = []
        if isinstance(orig.get("photo_url"), str) and orig["photo_url"].strip():
            existing_photo_urls.append(orig["photo_url"].strip())
        elif isinstance(orig.get("photo_url"), dict) and isinstance(orig["photo_url"].get("url"), str):
            u = orig["photo_url"]["url"].strip()
            v_res = verify_image_url(u, img_cache, skip_network=skip_network)
            if v_res.get("ok"):
                verified_photos.append({"url": v_res["url"], "category": "quadras", "source": "normalized_legacy_photo"})

        for p in (orig.get("photos") or []):
            if isinstance(p, str) and p.strip():
                existing_photo_urls.append(p.strip())
            elif isinstance(p, dict) and isinstance(p.get("url"), str):
                u = p["url"].strip()
                v_res = verify_image_url(u, img_cache, skip_network=skip_network)
                if v_res.get("ok"):
                    verified_photos.append({"url": v_res["url"], "category": "quadras", "source": "normalized_legacy_photo"})

        if not existing_photo_urls and not verified_photos:
            candidates_ordered: list[dict[str, str]] = []
            for p in ((ds or {}).get("fotos") or []):
                pu = p.get("url") if isinstance(p, dict) else p
                if isinstance(pu, str):
                    candidates_ordered.append({"url": pu, "category": "quadras", "source": "curated_dataset"})
            for wc in (web_sig.get("photo_candidates") or []):
                candidates_ordered.append({"url": wc["url"], "category": wc.get("category", "estrutura"), "source": "official_website"})
            for cand in candidates_ordered[:6]:
                v_res = verify_image_url(cand["url"], img_cache, skip_network=skip_network)
                if v_res.get("ok"):
                    verified_photos.append({"url": v_res["url"], "category": cand["category"], "source": cand["source"]})
                    if len(verified_photos) >= 5:
                        break

        if verified_photos:
            urls_clean = list(dict.fromkeys(vp["url"] for vp in verified_photos))
            # Allow fixing legacy dict photo_url / photos OR filling empty photo_url
            is_legacy_dict_photo = isinstance(orig.get("photo_url"), dict) or any(isinstance(x, dict) for x in (orig.get("photos") or []))
            if is_empty_val(merged, "photo_url") or is_legacy_dict_photo:
                if set_if_missing(
                    "photo_url",
                    urls_clean[0],
                    verified_photos[0]["source"],
                    urls_clean[0],
                    "HTTP 200 image/* verified",
                    allow_override=is_legacy_dict_photo,
                ):
                    photos_verified_count += 1
            if is_empty_val(merged, "photos") or is_legacy_dict_photo:
                set_if_missing("photos", urls_clean, verified_photos[0]["source"], urls_clean[0], allow_override=is_legacy_dict_photo)

        # Build photo_categories from verified existing or newly verified photos
        final_photo_urls = []
        if isinstance(merged.get("photo_url"), str) and merged["photo_url"].strip():
            final_photo_urls.append(merged["photo_url"].strip())
        for p in (merged.get("photos") or []):
            if isinstance(p, str) and p.strip() and p.strip() not in final_photo_urls:
                final_photo_urls.append(p.strip())
        if final_photo_urls and is_empty_val(merged, "photo_categories") and not is_field_locked(orig, "photo_categories"):
            cat_map: dict[str, list[str]] = defaultdict(list)
            vp_cat_lookup = {vp["url"]: vp["category"] for vp in verified_photos}
            for u in final_photo_urls[:10]:
                cat_map[vp_cat_lookup.get(u, "quadras")].append(u)
            set_if_missing("photo_categories", dict(cat_map), "photo_categorization", loc_id)

        # 11) Create missing `fields` subdocs (NEVER 0 fields) + patch missing field surface/is_covered
        raw_det = (ds or {}).get("detalhe_quadras") or ext.get("detalhe_quadras") or merged.get("description") or merged.get("name") or ""
        raw_piso = (ds or {}).get("tipo_piso") or ext.get("tipo_piso")
        inferred_mod, inferred_surf, inferred_cov = infer_modality_and_surface(raw_det, raw_piso or (extra_surfaces[0] if extra_surfaces else None))

        if orig_fields_count == 0:
            qtd = (ds or {}).get("qtd_quadras")
            count_to_create = qtd if (isinstance(qtd, int) and 1 <= qtd <= 12) else 1
            for idx in range(count_to_create):
                fields_to_create.append({
                    "name": f"Quadra {idx + 1}",
                    "type": inferred_mod,
                    "surface": inferred_surf,
                    "is_covered": bool(inferred_cov or web_sig.get("has_covered_field")),
                })
        else:
            # Patch existing fields whose `surface` is null or `is_covered` is false when unambiguous evidence exists
            has_uncovered_mention = bool(re.search(r"\b(descoberta|descobertas|aberta|abertas)\b", norm_text(raw_det)))
            all_fields_covered_evidence = bool((inferred_cov or web_sig.get("has_covered_field")) and not has_uncovered_mention)
            for f in fields:
                fdata = f.get("data") or {}
                fid = f.get("id")
                if not fid:
                    continue
                fpatch: dict[str, Any] = {}
                if not fdata.get("surface"):
                    ftype = str(fdata.get("type") or "").upper()
                    cand_surf = None
                    if ftype == "AREIA":
                        cand_surf = "sand"
                    elif raw_piso:
                        cand_surf = normalize_surface(raw_piso)
                    elif len(extra_surfaces) == 1:
                        cand_surf = extra_surfaces[0]
                    elif ftype == inferred_mod and inferred_surf:
                        cand_surf = inferred_surf
                    if cand_surf:
                        fpatch["surface"] = cand_surf
                        fdata["surface"] = cand_surf
                if fdata.get("is_covered") is not True and all_fields_covered_evidence:
                    fpatch["is_covered"] = True
                    fdata["is_covered"] = True
                if fpatch:
                    field_patches.append({
                        "fieldId": fid,
                        "fieldName": fdata.get("name"),
                        "patch": fpatch,
                    })

        # Surface & coverage aggregates (derive from verified fields & curated field specs; website surfaces only as fallback)
        final_fields_count = orig_fields_count + len(fields_to_create)
        field_surfaces = [
            normalize_surface((f.get("data") or {}).get("surface")) for f in fields
        ] + [normalize_surface(f.get("surface")) for f in fields_to_create]
        surfaces = sorted({s for s in (field_surfaces + curated_surfaces) if s})
        if not surfaces and web_surfaces:
            surfaces = sorted({s for s in web_surfaces if s})
        has_covered = bool(
            merged.get("has_covered_field")
            or any(bool((f.get("data") or {}).get("is_covered")) for f in fields)
            or any(bool(f.get("is_covered")) for f in fields_to_create)
            or web_sig.get("has_covered_field")
            or inferred_cov
        )
        if surfaces and merged.get("active_field_surfaces") != surfaces:
            patch["active_field_surfaces"] = surfaces
            merged["active_field_surfaces"] = surfaces
        if has_covered and merged.get("has_covered_field") is not True:
            patch["has_covered_field"] = True
            merged["has_covered_field"] = True
        if merged.get("has_covered_field") is True and is_empty_val(merged, "rain_policy"):
            set_if_missing("rain_policy", "COVERED", "derived_field_coverage", loc_id, "quadra com is_covered/has_covered_field=true")

        if fields_to_create:
            patch["field_count"] = final_fields_count
            patch["has_active_fields"] = True
            merged["field_count"] = final_fields_count
            merged["has_active_fields"] = True
            active_types = sorted({f["type"] for f in fields_to_create})
            if not merged.get("primary_field_type"):
                patch["primary_field_type"] = active_types[0]
                patch["active_field_types"] = active_types

        # 12) Missing `description`: compose strictly factual PT-BR summary from verified fields
        raw_desc = str(merged.get("description") or "").strip()
        is_importer_stub_desc = bool(
            orig.get("owner_id") == "system-venue-import"
            and re.match(r"^.+ — quadras? de futebol em .+\.$", raw_desc)
        )
        if is_empty_val(merged, "description") or len(raw_desc) < 15 or is_importer_stub_desc:
            factual_desc = compose_factual_description(merged, fields, fields_to_create)
            if factual_desc:
                set_if_missing(
                    "description",
                    factual_desc,
                    "factual_composer",
                    loc_id,
                    "composta estritamente a partir dos campos verificados do cadastro",
                    allow_override=is_importer_stub_desc,
                )

        # Compute completeness score & partner verification
        comp_score, missing_keys = compute_completeness(merged, final_fields_count, has_priced_field)
        if orig.get("profile_completeness_score") != comp_score:
            patch["profile_completeness_score"] = comp_score
        if orig.get("profile_completeness_missing") != missing_keys:
            patch["profile_completeness_missing"] = missing_keys
        merged["profile_completeness_score"] = comp_score
        merged["profile_completeness_missing"] = missing_keys

        partner_ok = bool(merged.get("is_verified") is True and merged.get("is_active") is not False and comp_score >= 85)
        if merged.get("is_partner_verified") != partner_ok:
            patch["is_partner_verified"] = partner_ok
            merged["is_partner_verified"] = partner_ok

        if provenance and (patch or field_patches or fields_to_create):
            ext_next = dict(orig.get("external_data") or {})
            ext_next["field_provenance"] = provenance
            ext_next["last_multi_source_enrichment"] = {
                "round": "R11",
                "enriched_at": enriched_at,
            }
            patch["external_data"] = ext_next

        count_gaps(merged, final_fields_count, after_gaps)
        if patch or fields_to_create or field_patches:
            plans.append({
                "locationId": loc_id,
                "name": orig.get("name"),
                "city": merged.get("city"),
                "state": merged.get("state"),
                "isCuratedPreImport": bool(item.get("isCuratedPreImport")),
                "coordUpgraded": coord_upgraded,
                "patch": patch,
                "fieldPatches": field_patches,
                "fieldsToCreate": fields_to_create,
                "completenessBefore": compute_completeness(orig, orig_fields_count, has_priced_field)[0],
                "completenessAfter": comp_score,
            })

    dedup_proposals = build_semantic_dedup_proposals(locations, telemetry_all, centroid_coords)

    if not skip_network:
        save_cache(cep_cache_path, cep_cache)
        save_cache(awesome_cep_cache_path, awesome_cep_cache)
        save_cache(web_cache_path, web_cache)
        save_cache(nom_cache_path, nom_cache)
        save_cache(nom_rev_cache_path, nom_rev_cache)
        save_cache(viacep_search_cache_path, viacep_search_cache)
        save_cache(img_cache_path, img_cache)
        save_cache(overpass_cache_path, overpass_cache)

    result = {
        "generatedAt": enriched_at,
        "round": "R11",
        "totalLocations": len(locations),
        "locationsUpdated": len(plans),
        "fieldsToCreateTotal": sum(len(p["fieldsToCreate"]) for p in plans),
        "fieldPatchesTotal": sum(len(p.get("fieldPatches") or []) for p in plans),
        "coordsRepaired": coords_repaired,
        "photosVerified": photos_verified_count,
        "beforeGaps": before_gaps,
        "afterGaps": after_gaps,
        "sourceHits": source_hits,
        "conflicts": conflicts,
        "dedupProposals": dedup_proposals,
        "plans": plans,
    }

    lines = [
        "# Multi-Source Venue Enrichment Report (R11)",
        "",
        f"- Generated at: `{enriched_at}`",
        f"- Total locations audited: **{len(locations)}**",
        f"- Locations with non-destructive enrichment patches: **{len(plans)}**",
        f"- Missing `fields` subdocs planned for creation: **{result['fieldsToCreateTotal']}**",
        f"- Existing `fields` subdocs with surface/coverage repairs: **{result['fieldPatchesTotal']}**",
        f"- Centroid coordinates upgraded to street/venue precision: **{coords_repaired}**",
        f"- Verified real `photo_url` updates (HTTP 200 image/*): **{photos_verified_count}**",
        f"- Safe semantic duplicate deactivation proposals (`games_count == 0`): **{len(dedup_proposals)}**",
        "",
        f"## Coverage Before vs After (Missing Counts across {len(locations)} Locations)",
        "",
        "| Field / Gap | Missing Before | Missing After | Delta Filled |",
        "|---|---:|---:|---:|",
    ]
    all_gap_keys = sorted(set(before_gaps.keys()) | set(after_gaps.keys()))
    for gk in all_gap_keys:
        b = before_gaps.get(gk, 0)
        a = after_gaps.get(gk, 0)
        lines.append(f"| `{gk}` | {b} | {a} | {b - a:+d} |")

    lines += ["", "## Source Contributions", ""]
    for src, cnt in sorted(source_hits.items(), key=lambda kv: -kv[1]):
        lines.append(f"- `{src}`: **{cnt}** field fills")

    if dedup_proposals:
        lines += ["", f"## Safe Deduplication Plan (Semantic Duplicates with `games_count == 0`) ({len(dedup_proposals)})", ""]
        for dp in dedup_proposals:
            lines.append(
                f"- Deactivate `{dp['duplicateLocationId']}` ({dp['duplicateName']}) -> keep `{dp['canonicalLocationId']}` ({dp['canonicalName']}) [{dp['city']}/{dp['state']}] | games={dp['gamesCountOnDuplicate']} | reasons={','.join(dp['reasons'])}"
            )

    if conflicts:
        lines += ["", f"## Flagged Non-Overwritten Source Conflicts ({len(conflicts)})", ""]
        for c in conflicts[:40]:
            lines.append(
                f"- `{c['location_id']}` ({c['name']}): `{c['field']}` kept=`{c['existing']}` vs candidate=`{c['candidate']}` (`{c['source']}`)"
            )

    return result, "\n".join(lines) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description="Run R11 multi-source venue enrichment")
    parser.add_argument("--snapshot", default="/tmp/futeba-venues-snapshot.json")
    parser.add_argument("--telemetry", default="/tmp/futeba-telemetry-snapshot.json")
    parser.add_argument("--repo-root", default=".")
    parser.add_argument("--cache-dir", default="/tmp/futeba-enrichment-cache")
    parser.add_argument("--out-json", default="scripts/data/enrichment/enrichment-r11-multi-source.json")
    parser.add_argument("--out-report", default="scripts/data/enrichment/enrichment-r11-report.md")
    parser.add_argument("--skip-network", action="store_true")
    parser.add_argument("--max-nominatim", type=int, default=120)
    parser.add_argument("--include-curated-unimported", action="store_true")
    args = parser.parse_args()

    result, report_md = run_enrichment(
        snapshot_path=args.snapshot,
        telemetry_path=args.telemetry,
        repo_root=args.repo_root,
        cache_dir=args.cache_dir,
        skip_network=args.skip_network,
        max_nominatim=args.max_nominatim,
        include_curated_unimported=args.include_curated_unimported,
    )
    os.makedirs(os.path.dirname(args.out_json), exist_ok=True)
    with open(args.out_json, "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
    with open(args.out_report, "w", encoding="utf-8") as f:
        f.write(report_md)

    print(
        json.dumps(
            {
                "ok": True,
                "round": result["round"],
                "totalLocations": result["totalLocations"],
                "locationsUpdated": result["locationsUpdated"],
                "fieldsToCreateTotal": result["fieldsToCreateTotal"],
                "fieldPatchesTotal": result["fieldPatchesTotal"],
                "coordsRepaired": result["coordsRepaired"],
                "photosVerified": result["photosVerified"],
                "dedupProposals": len(result["dedupProposals"]),
                "conflicts": len(result["conflicts"]),
                "outJson": args.out_json,
                "outReport": args.out_report,
            },
            ensure_ascii=False,
        )
    )


if __name__ == "__main__":
    main()
