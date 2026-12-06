#!/usr/bin/env python3
"""
Multi-source non-destructive enrichment engine (R10) for Futeba dos Parcas venues.

Crosses 5 independent data sources:
  1. Curated city/region datasets (scripts/data/venues-*.json) + CURATED + Maps R9 evidence
  2. OpenStreetMap local candidates (scripts/data/osm-candidates/*.json) + Nominatim fallback
  3. BrasilAPI CEP v2 + ViaCEP (address normalization, UF->time_zone, CEP coordinates)
  4. Official website HTML/JSON-LD parser (hours, WhatsApp, Instagram, surface, rain policy, amenities)
  5. Futeba internal telemetry (/tmp/futeba-telemetry-snapshot.json: games, GPS reliability, reviews)

Reconciles strictly non-destructively: existing non-empty verified/owner fields on Firestore docs
are NEVER overwritten (except exact importer default 08:00-23:59 hours when better hours exist),
records per-field provenance in `external_data.field_provenance`, flags source conflicts, and
computes `profile_completeness_score` / `profile_completeness_missing` / `is_partner_verified`.
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
import glob
import html as html_lib
import json
import os
import re
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

USER_AGENT = "FutebaDosParcasEnricher/1.0 (+https://futebadosparcas.com.br)"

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
    "do", "da", "de", "dos", "das", "no", "na", "em", "e", "o", "a",
}

WEEKDAY_KEYS = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"]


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


def significant_tokens(name: Any) -> set[str]:
    return {t for t in norm_text(name).split() if len(t) > 2 and t not in NAME_STOPWORDS}


def normalize_surface(raw: Any) -> str | None:
    s = norm_text(raw)
    if not s:
        return None
    if "sintet" in s or "artificial" in s or "society" in s:
        return "synthetic_grass"
    if "natural" in s or ("grama" in s and "sintet" not in s):
        return "natural_grass"
    if "madeira" in s or "taco" in s:
        return "wood"
    if "areia" in s or "sand" in s or "futevolei" in s or "beach" in s:
        return "sand"
    if "cimento" in s or "concreto" in s:
        return "concrete"
    if "poli" in s or "salao" in s or "futsal" in s:
        return "multisport"
    return None


def infer_timezone_from_uf(uf: Any) -> str | None:
    if not isinstance(uf, str):
        return None
    return UF_TO_TIMEZONE.get(uf.strip().upper())


def parse_hours_string_to_by_day(horarios: Any) -> tuple[str | None, str | None, dict[str, Any] | None]:
    """Converts string/dict operating hours like '08:00-23:00' or 'seg-sab 08:00-23:00' into canonical schedules."""
    if isinstance(horarios, dict):
        by_day = {}
        for k in WEEKDAY_KEYS:
            if k in horarios and isinstance(horarios[k], dict):
                by_day[k] = {
                    "open": str(horarios[k].get("open") or "08:00"),
                    "close": str(horarios[k].get("close") or "23:00"),
                    "closed": bool(horarios[k].get("closed", False)),
                }
        if by_day:
            first_open = next((v["open"] for v in by_day.values() if not v.get("closed")), None)
            first_close = next((v["close"] for v in by_day.values() if not v.get("closed")), None)
            return first_open, first_close, by_day
        return None, None, None

    if not isinstance(horarios, str) or not horarios.strip():
        return None, None, None

    txt = horarios.strip()
    m = re.search(
        r"\b(2[0-3]|[01]?\d)(?:[:h]([0-5]\d))?(?!\d)\s*(?:-|a|às|as|ate|até)\s*(2[0-3]|[01]?\d)(?:[:h]([0-5]\d))?(?!\d)",
        txt,
        re.I,
    )
    if not m:
        return None, None, None
    open_t = f"{int(m.group(1)):02d}:{m.group(2) or '00'}"
    close_t = f"{int(m.group(3)):02d}:{m.group(4) or '00'}"

    low = norm_text(txt)
    closed_sun = "seg a sab" in low or "seg sab" in low or "fecha dom" in low
    closed_weekend = "seg a sex" in low or "seg sex" in low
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
    has_photos = bool((isinstance(loc.get("photo_url"), str) and loc["photo_url"].strip()) or len(photos) > 0)
    amenities = loc.get("amenities") if isinstance(loc.get("amenities"), list) else []
    amenities_norm = loc.get("amenities_normalized") if isinstance(loc.get("amenities_normalized"), list) else []
    has_amenities = len(amenities) > 0 or len(amenities_norm) > 0

    lat = loc.get("latitude")
    lng = loc.get("longitude")
    has_geo = isinstance(lat, (int, float)) and isinstance(lng, (int, float)) and not (lat == 0 and lng == 0)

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


def extract_website_signals(html_text: str, url: str) -> dict[str, Any]:
    """Extracts structured contact, hours, amenities, surface and rain cues with literal quotes."""
    signals: dict[str, Any] = {"source_url": url, "evidence": {}}
    if not html_text:
        return signals

    # 1) JSON-LD scripts
    for match in re.finditer(r'<script[^>]+type=["\']application/ld\+json["\'][^>]*>(.*?)</script>', html_text, re.I | re.S):
        raw_json = match.group(1).strip()
        try:
            parsed = json.loads(raw_json)
            items = parsed if isinstance(parsed, list) else [parsed]
            for item in items:
                if not isinstance(item, dict):
                    continue
                if isinstance(item.get("telephone"), str) and item["telephone"].strip():
                    signals.setdefault("phone", item["telephone"].strip())
                    signals["evidence"]["phone"] = f'JSON-LD telephone: "{item["telephone"].strip()[:80]}"'
                if isinstance(item.get("openingHours"), (str, list)):
                    oh = item["openingHours"][0] if isinstance(item["openingHours"], list) and item["openingHours"] else str(item["openingHours"])
                    if isinstance(oh, str) and oh.strip():
                        signals.setdefault("raw_hours", oh.strip())
                        signals["evidence"]["hours"] = f'JSON-LD openingHours: "{oh.strip()[:80]}"'
                geo = item.get("geo")
                if isinstance(geo, dict) and geo.get("latitude") and geo.get("longitude"):
                    try:
                        lat, lng = float(geo["latitude"]), float(geo["longitude"])
                        if -35.0 <= lat <= 6.0 and -75.0 <= lng <= -30.0:
                            signals.setdefault("latitude", lat)
                            signals.setdefault("longitude", lng)
                            signals["evidence"]["geolocation"] = f"JSON-LD geo: ({lat}, {lng})"
                    except (TypeError, ValueError):
                        pass
                desc = item.get("description")
                if isinstance(desc, str) and len(desc.strip()) >= 20:
                    signals.setdefault("description", html_lib.unescape(desc.strip())[:400])
        except json.JSONDecodeError:
            continue

    # 2) WhatsApp link
    wa_m = re.search(r"(?:wa\.me/|api\.whatsapp\.com/send\?phone=)(\+?55\d{10,11}|\d{10,11})", html_text, re.I)
    if wa_m:
        signals["whatsapp"] = digits_only(wa_m.group(1))
        signals["evidence"]["whatsapp"] = wa_m.group(0)[:80]

    # 3) Instagram handle
    ig_m = re.search(r"https?://(?:www\.)?instagram\.com/([A-Za-z0-9_.]{2,35})", html_text, re.I)
    if ig_m and ig_m.group(1).lower() not in {"p", "reel", "explore", "accounts"}:
        signals["instagram"] = f"@{ig_m.group(1).strip('/')}"
        signals["evidence"]["instagram"] = ig_m.group(0)[:80]

    # 4) Strip HTML tags for literal keyword quotes
    plain = re.sub(r"<script\b[^>]*>.*?</script>|<style\b[^>]*>.*?</style>", " ", html_text, flags=re.I | re.S)
    plain = html_lib.unescape(re.sub(r"<[^>]+>", " ", plain))
    plain = re.sub(r"\s+", " ", plain).strip()
    plain_low = norm_text(plain)

    # Meta description fallback
    if "description" not in signals:
        meta_m = re.search(r'<meta[^>]+name=["\']description["\'][^>]+content=["\']([^"\']{20,300})["\']', html_text, re.I)
        if meta_m:
            signals["description"] = html_lib.unescape(meta_m.group(1).strip())

    # Amenities & Rain / Coverage / Surface
    amenities = []
    amenity_cues = [
        ("parking", ["estacionamento", "parking"]),
        ("shower", ["vestiario", "ducha", "chuveiro"]),
        ("bbq", ["churrasqueira", "area gourmet", "espaco churrasco"]),
        ("bar", ["lanchonete", "bar", "cerveja", "cantina"]),
        ("lighting", ["iluminacao led", "refletores", "iluminacao profissional"]),
        ("wifi", ["wi-fi", "wifi"]),
    ]
    for key, terms in amenity_cues:
        for term in terms:
            if term in plain_low:
                amenities.append(key)
                break
    if amenities:
        signals["amenities"] = sorted(set(amenities))

    if any(p in plain_low for p in ("quadra coberta", "quadras cobertas", "campo coberto", "campos cobertos", "estrutura coberta")):
        signals["has_covered_field"] = True
        signals["rain_policy"] = "COVERED"
        signals["evidence"]["rain_policy"] = "citação explícita de estrutura coberta no site oficial"

    surfaces = []
    for surf_term in ("grama sintetica", "grama natural", "futsal", "areia", "taco"):
        if surf_term in plain_low:
            ns = normalize_surface(surf_term)
            if ns and ns not in surfaces:
                surfaces.append(ns)
    if surfaces:
        signals["surfaces"] = surfaces

    return signals


def http_get_json(url: str, timeout: float = 5.0) -> Any | None:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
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
    is_covered = any(k in low for k in ("coberta", "coberto", "ginásio", "ginasio", "ginásio"))
    surface = normalize_surface(raw_piso) or normalize_surface(low)
    if "areia" in low or "futevolei" in low or "beach" in low:
        return "AREIA", surface or "sand", is_covered
    if "futsal" in low or "salao" in low or "ginasio" in low:
        return "FUTSAL", surface or "multisport", is_covered
    if "campo" in low and "society" not in low and "sintet" not in low:
        return "CAMPO", surface or "natural_grass", is_covered
    return "SOCIETY", surface or "synthetic_grass", is_covered


def load_curated_datasets(repo_root: str) -> tuple[dict[tuple[str, str], dict[str, Any]], dict[str, dict[str, Any]]]:
    by_city_name: dict[tuple[str, str], dict[str, Any]] = {}
    by_phone_tail: dict[str, dict[str, Any]] = {}
    for path in sorted(glob.glob(os.path.join(repo_root, "scripts/data/venues-*.json"))):
        try:
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
        except Exception:
            continue
        for v in data.get("venues", []):
            end = v.get("endereco") or {}
            city = end.get("cidade") or ""
            name = v.get("nome") or ""
            if city and name:
                by_city_name[(norm_text(city), norm_text(name))] = v
            for ph_key in ("telefone", "whatsapp"):
                dg = digits_only(v.get(ph_key))
                if len(dg) >= 8:
                    by_phone_tail[dg[-8:]] = v
    return by_city_name, by_phone_tail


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
            "latitude": lat_f,
            "longitude": lng_f,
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


def geocode_nominatim(loc_data: dict[str, Any], cache: dict[str, Any]) -> dict[str, Any] | None:
    city = str(loc_data.get("city") or "").strip()
    state = str(loc_data.get("state") or "").strip()
    name = str(loc_data.get("name") or "").strip()
    street = str(loc_data.get("street") or loc_data.get("address") or "").strip()
    key = f"{norm_text(name)}|{norm_text(street)}|{norm_text(city)}|{state.upper()}"
    if key in cache:
        return cache[key]

    queries = []
    if street and city and state:
        queries.append(f"{street}, {city}, {state}, Brazil")
    if name and city and state:
        queries.append(f"{name}, {city}, {state}, Brazil")

    found = None
    for q in queries:
        url = "https://nominatim.openstreetmap.org/search?" + urllib.parse.urlencode(
            {"format": "json", "limit": 2, "countrycodes": "br", "q": q}
        )
        time.sleep(1.05)
        rows = http_get_json(url, timeout=6.0)
        if isinstance(rows, list) and rows:
            top = rows[0]
            try:
                lat, lon = float(top["lat"]), float(top["lon"])
                if -35.0 <= lat <= 6.0 and -75.0 <= lon <= -30.0:
                    found = {
                        "latitude": lat,
                        "longitude": lon,
                        "display_name": top.get("display_name"),
                        "query": q,
                    }
                    break
            except (KeyError, TypeError, ValueError):
                continue

    cache[key] = found
    return found


def run_enrichment(
    snapshot_path: str,
    telemetry_path: str,
    repo_root: str,
    cache_dir: str,
    skip_network: bool = False,
    max_nominatim: int = 45,
) -> tuple[dict[str, Any], str]:
    with open(snapshot_path, "r", encoding="utf-8") as f:
        locations = json.load(f)
    if os.path.exists(telemetry_path):
        with open(telemetry_path, "r", encoding="utf-8") as f:
            telemetry_all = json.load(f).get("byLocation", {})
    else:
        telemetry_all = {}

    curated_by_cn, curated_by_phone = load_curated_datasets(repo_root)
    osm_by_city = load_osm_candidates(repo_root)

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
    web_cache_path = os.path.join(cache_dir, "website_cache.json")
    nom_cache_path = os.path.join(cache_dir, "nominatim_cache.json")
    cep_cache = load_cache(cep_cache_path)
    web_cache = load_cache(web_cache_path)
    nom_cache = load_cache(nom_cache_path)

    # Pre-warm CEP and Website caches concurrently when network is allowed
    if not skip_network:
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
            w = d.get("website")
            if isinstance(w, str) and w.startswith(("http://", "https://")) and "google." not in w and "instagram.com" not in w and "facebook.com" not in w:
                if w not in web_cache:
                    urls_needed.add(w)

        with ThreadPoolExecutor(max_workers=8) as pool:
            futs = [pool.submit(fetch_cep_info, c, cep_cache) for c in sorted(ceps_needed)]
            for _ in as_completed(futs):
                pass

        def _scrape_url(u: str) -> None:
            html_doc = http_get_text(u, timeout=5.0)
            web_cache[u] = extract_website_signals(html_doc, u) if html_doc else {}

        with ThreadPoolExecutor(max_workers=8) as pool:
            futs = [pool.submit(_scrape_url, u) for u in sorted(urls_needed)]
            for _ in as_completed(futs):
                pass

    enriched_at = datetime.now(timezone.utc).isoformat()
    before_gaps: dict[str, int] = {}
    after_gaps: dict[str, int] = {}
    source_hits: dict[str, int] = {}
    conflicts: list[dict[str, Any]] = []
    plans: list[dict[str, Any]] = []
    nom_requests_made = 0

    def is_empty_val(d: dict[str, Any], k: str) -> bool:
        val = d.get(k)
        if val is None:
            return True
        if isinstance(val, str):
            return not val.strip()
        if isinstance(val, list):
            return len(val) == 0
        if isinstance(val, dict):
            return len(val) == 0
        return False

    def count_gaps(loc: dict[str, Any], fields_count: int, bucket: dict[str, int]) -> None:
        gap_keys = [
            "cep", "phone", "whatsapp", "instagram", "website", "description",
            "latitude", "longitude", "time_zone", "opening_hours_by_day",
            "rain_policy", "amenities", "photo_url", "profile_completeness_score",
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

        def set_if_missing(field: str, value: Any, source: str, url_or_id: str, quote: str | None = None) -> None:
            if value is None or (isinstance(value, str) and not value.strip()) or (isinstance(value, (list, dict)) and len(value) == 0):
                return
            if not is_empty_val(merged, field):
                # Detect notable conflict on phone/cep without overwriting owner value
                if field in {"phone", "cep"} and digits_only(merged[field]) != digits_only(value):
                    conflicts.append({
                        "location_id": loc_id,
                        "name": orig.get("name"),
                        "field": field,
                        "existing": merged[field],
                        "candidate": value,
                        "source": source,
                    })
                    if field == "phone" and is_empty_val(merged, "whatsapp"):
                        cand_dg = digits_only(value)
                        if re.match(r"^(?:55)?\d{2}9\d{8}$", cand_dg):
                            set_if_missing("whatsapp", value, source, url_or_id, quote)
                return
            merged[field] = value
            patch[field] = value
            provenance[field] = {
                "source": source,
                "ref": url_or_id,
                "quote": quote,
                "enriched_at": enriched_at,
            }
            source_hits[source] = source_hits.get(source, 0) + 1

        # Match curated dataset & maps R9 & OSM & Website & Telemetry
        ds = curated_by_cn.get((norm_text(orig.get("city")), norm_text(orig.get("name"))))
        if not ds:
            ph = digits_only(orig.get("phone")) or digits_only(orig.get("whatsapp"))
            if len(ph) >= 8:
                ds = curated_by_phone.get(ph[-8:])
        osm = match_osm_candidate(orig, osm_by_city)
        maps_row = maps_by_id.get(loc_id)
        tele = telemetry_all.get(loc_id)
        web_sig = web_cache.get(orig.get("website") or "", {})

        # 1) Curated dataset
        if ds:
            ds_ref = (ds.get("fontes") or [{}])[0].get("url", "curated-dataset")
            ds_end = ds.get("endereco") or {}
            set_if_missing("cep", ds_end.get("cep"), "curated_dataset", ds_ref)
            set_if_missing("street", ds_end.get("rua"), "curated_dataset", ds_ref)
            set_if_missing("neighborhood", ds_end.get("bairro"), "curated_dataset", ds_ref)
            set_if_missing("district", ds_end.get("bairro"), "curated_dataset", ds_ref)
            set_if_missing("phone", ds.get("telefone"), "curated_dataset", ds_ref)
            set_if_missing("whatsapp", ds.get("whatsapp"), "curated_dataset", ds_ref)
            set_if_missing("instagram", ds.get("instagram"), "curated_dataset", ds_ref)
            set_if_missing("website", ds.get("site"), "curated_dataset", ds_ref)
            o_t, c_t, by_day = parse_hours_string_to_by_day(ds.get("horarios"))
            if by_day:
                set_if_missing("opening_hours_by_day", by_day, "curated_dataset", ds_ref)
                if orig.get("opening_time") == "08:00" and orig.get("closing_time") == "23:59" and o_t and c_t:
                    patch["opening_time"] = o_t
                    patch["closing_time"] = c_t
                    merged["opening_time"] = o_t
                    merged["closing_time"] = c_t

        # 2) CEP lookup (BrasilAPI v2 / ViaCEP) + UF -> time_zone
        cep_digits = digits_only(merged.get("cep"))
        cep_info = cep_cache.get(cep_digits) if len(cep_digits) == 8 else None
        if cep_info:
            src_name = cep_info["source"]
            set_if_missing("street", cep_info.get("street"), src_name, f"cep:{cep_digits}")
            set_if_missing("neighborhood", cep_info.get("neighborhood"), src_name, f"cep:{cep_digits}")
            set_if_missing("district", cep_info.get("neighborhood"), src_name, f"cep:{cep_digits}")
            set_if_missing("city", cep_info.get("city"), src_name, f"cep:{cep_digits}")
            set_if_missing("state", cep_info.get("state"), src_name, f"cep:{cep_digits}")
            if cep_info.get("latitude") is not None and cep_info.get("longitude") is not None:
                set_if_missing("latitude", cep_info["latitude"], src_name, f"cep:{cep_digits}")
                set_if_missing("longitude", cep_info["longitude"], src_name, f"cep:{cep_digits}")

        tz = infer_timezone_from_uf(merged.get("state"))
        if tz:
            set_if_missing("time_zone", tz, "uf_timezone_map", str(merged.get("state")))

        # 3) Local OSM candidate + Nominatim fallback
        if osm:
            osm_ref = (osm.get("fontes") or [{}])[0].get("url", "osm-local")
            coords = osm.get("coordenadas") or {}
            if coords.get("lat") and coords.get("lon"):
                set_if_missing("latitude", float(coords["lat"]), "osm_local", osm_ref)
                set_if_missing("longitude", float(coords["lon"]), "osm_local", osm_ref)
            osm_end = osm.get("endereco") or {}
            set_if_missing("street", osm_end.get("rua"), "osm_local", osm_ref)
            set_if_missing("neighborhood", osm_end.get("bairro"), "osm_local", osm_ref)
            set_if_missing("cep", osm_end.get("cep"), "osm_local", osm_ref)

        if not skip_network and (is_empty_val(merged, "latitude") or is_empty_val(merged, "longitude")):
            nom_key = f"{norm_text(merged.get('name'))}|{norm_text(merged.get('street') or merged.get('address'))}|{norm_text(merged.get('city'))}|{str(merged.get('state') or '').upper()}"
            if nom_key in nom_cache or nom_requests_made < max_nominatim:
                was_cached = nom_key in nom_cache
                nom_res = geocode_nominatim(merged, nom_cache)
                if not was_cached:
                    nom_requests_made += 1
                if nom_res:
                    set_if_missing("latitude", nom_res["latitude"], "osm_nominatim", nom_res.get("query", "nominatim"))
                    set_if_missing("longitude", nom_res["longitude"], "osm_nominatim", nom_res.get("query", "nominatim"))

        # 4) Google Maps R9 evidence (validated city match)
        if maps_row:
            addr = (maps_row.get("addr") or "").replace("Endereço:", "").strip()
            if norm_text(merged.get("city")) in norm_text(addr):
                maps_ref = "maps-evidence-r9:" + loc_id
                ph = (maps_row.get("phone") or "").replace("Telefone:", "").strip()
                set_if_missing("phone", ph, "maps_r9", maps_ref)
                web = maps_row.get("web") or ""
                if "instagram.com/" in web:
                    handle = "@" + web.split("instagram.com/")[1].split("?")[0].strip("/")
                    set_if_missing("instagram", handle, "maps_r9", maps_ref)
                elif web and "google." not in web:
                    set_if_missing("website", web.split("?")[0] if "facebook.com" in web else web, "maps_r9", maps_ref)
                st_map = {"PERM": "PERMANENTLY_CLOSED", "TEMP": "TEMPORARILY_CLOSED"}.get(maps_row.get("closed") or "")
                if st_map:
                    set_if_missing("operational_status", st_map, "maps_r9", maps_ref)

        # 5) Official website extractor signals
        if web_sig:
            w_url = web_sig.get("source_url", str(merged.get("website") or ""))
            ev = web_sig.get("evidence", {})
            set_if_missing("phone", web_sig.get("phone"), "official_website", w_url, ev.get("phone"))
            set_if_missing("whatsapp", web_sig.get("whatsapp"), "official_website", w_url, ev.get("whatsapp"))
            set_if_missing("instagram", web_sig.get("instagram"), "official_website", w_url, ev.get("instagram"))
            set_if_missing("description", web_sig.get("description"), "official_website", w_url)
            if web_sig.get("latitude") and web_sig.get("longitude"):
                set_if_missing("latitude", web_sig["latitude"], "official_website", w_url, ev.get("geolocation"))
                set_if_missing("longitude", web_sig["longitude"], "official_website", w_url, ev.get("geolocation"))
            if web_sig.get("raw_hours"):
                o_t, c_t, by_day = parse_hours_string_to_by_day(web_sig["raw_hours"])
                set_if_missing("opening_hours_by_day", by_day, "official_website", w_url, ev.get("hours"))
            set_if_missing("rain_policy", web_sig.get("rain_policy"), "official_website", w_url, ev.get("rain_policy"))
            if web_sig.get("amenities"):
                set_if_missing("amenities", web_sig["amenities"], "official_website", w_url)

        # 6) Default fallback opening_hours_by_day from existing explicit venue hours (when not 08:00-23:59 default or has operating_days)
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

        # 7) Internal telemetry (games, check-in GPS reliability, multidimensional ratings)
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

        # 8) Create missing `fields` ONLY when 0 fields currently exist and dataset/text specifies structure
        if orig_fields_count == 0:
            raw_det = (ds or {}).get("detalhe_quadras") or merged.get("description") or merged.get("name") or ""
            raw_piso = (ds or {}).get("tipo_piso")
            qtd = (ds or {}).get("qtd_quadras")
            if isinstance(qtd, int) and 1 <= qtd <= 12:
                mod, surf, cov = infer_modality_and_surface(raw_det, raw_piso)
                for idx in range(qtd):
                    fields_to_create.append({
                        "name": f"Quadra {idx + 1}",
                        "type": mod,
                        "surface": surf,
                        "is_covered": cov,
                    })
            elif ds or web_sig.get("surfaces") or normalize_surface(raw_det):
                mod, surf, cov = infer_modality_and_surface(raw_det, raw_piso or (web_sig.get("surfaces") or [None])[0])
                fields_to_create.append({
                    "name": "Quadra 1",
                    "type": mod,
                    "surface": surf,
                    "is_covered": bool(cov or web_sig.get("has_covered_field")),
                })

        # Surface & coverage aggregates
        final_fields_count = orig_fields_count + len(fields_to_create)
        surfaces = sorted({
            s for s in (
                [normalize_surface((f.get("data") or {}).get("surface")) for f in fields]
                + [normalize_surface(f.get("surface")) for f in fields_to_create]
                + (web_sig.get("surfaces") or [])
            ) if s
        })
        has_covered = bool(
            merged.get("has_covered_field")
            or any(bool((f.get("data") or {}).get("is_covered")) for f in fields)
            or any(bool(f.get("is_covered")) for f in fields_to_create)
            or web_sig.get("has_covered_field")
        )
        if surfaces and merged.get("active_field_surfaces") != surfaces:
            patch["active_field_surfaces"] = surfaces
            merged["active_field_surfaces"] = surfaces
        if has_covered and merged.get("has_covered_field") is not True:
            patch["has_covered_field"] = True
            merged["has_covered_field"] = True
            set_if_missing("rain_policy", "COVERED", "derived_field_coverage", loc_id)

        if fields_to_create:
            patch["field_count"] = final_fields_count
            patch["has_active_fields"] = True
            merged["field_count"] = final_fields_count
            merged["has_active_fields"] = True
            active_types = sorted({f["type"] for f in fields_to_create})
            if not merged.get("primary_field_type"):
                patch["primary_field_type"] = active_types[0]
                patch["active_field_types"] = active_types

        # Compute completeness score & partner verification
        comp_score, missing_keys = compute_completeness(merged, final_fields_count, has_priced_field)
        patch["profile_completeness_score"] = comp_score
        patch["profile_completeness_missing"] = missing_keys
        merged["profile_completeness_score"] = comp_score
        merged["profile_completeness_missing"] = missing_keys

        partner_ok = bool(merged.get("is_verified") is True and merged.get("is_active") is not False and comp_score >= 85)
        if merged.get("is_partner_verified") != partner_ok:
            patch["is_partner_verified"] = partner_ok
            merged["is_partner_verified"] = partner_ok

        if provenance:
            ext_next = dict(orig.get("external_data") or {})
            ext_next["field_provenance"] = provenance
            ext_next["last_multi_source_enrichment"] = {
                "round": "R10",
                "enriched_at": enriched_at,
            }
            patch["external_data"] = ext_next

        count_gaps(merged, final_fields_count, after_gaps)
        if patch or fields_to_create:
            plans.append({
                "locationId": loc_id,
                "name": orig.get("name"),
                "city": merged.get("city"),
                "state": merged.get("state"),
                "patch": patch,
                "fieldsToCreate": fields_to_create,
                "completenessBefore": compute_completeness(orig, orig_fields_count, has_priced_field)[0],
                "completenessAfter": comp_score,
            })

    if not skip_network:
        save_cache(cep_cache_path, cep_cache)
        save_cache(web_cache_path, web_cache)
        save_cache(nom_cache_path, nom_cache)

    result = {
        "generatedAt": enriched_at,
        "totalLocations": len(locations),
        "locationsUpdated": len(plans),
        "fieldsToCreateTotal": sum(len(p["fieldsToCreate"]) for p in plans),
        "beforeGaps": before_gaps,
        "afterGaps": after_gaps,
        "sourceHits": source_hits,
        "conflicts": conflicts,
        "plans": plans,
    }

    lines = [
        "# Multi-Source Venue Enrichment Report (R10)",
        "",
        f"- Generated at: `{enriched_at}`",
        f"- Total locations audited: **{len(locations)}**",
        f"- Locations with non-destructive enrichment patches: **{len(plans)}**",
        f"- Missing `fields` subdocs planned for creation: **{result['fieldsToCreateTotal']}**",
        "",
        "## Coverage Before vs After (Missing Counts across 243 Locations)",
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

    if conflicts:
        lines += ["", f"## Flagged Non-Overwritten Source Conflicts ({len(conflicts)})", ""]
        for c in conflicts[:40]:
            lines.append(
                f"- `{c['location_id']}` ({c['name']}): `{c['field']}` kept=`{c['existing']}` vs candidate=`{c['candidate']}` (`{c['source']}`)"
            )

    return result, "\n".join(lines) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description="Run R10 multi-source venue enrichment")
    parser.add_argument("--snapshot", default="/tmp/futeba-venues-snapshot.json")
    parser.add_argument("--telemetry", default="/tmp/futeba-telemetry-snapshot.json")
    parser.add_argument("--repo-root", default=".")
    parser.add_argument("--cache-dir", default="/tmp/futeba-enrichment-cache")
    parser.add_argument("--out-json", default="scripts/data/enrichment/enrichment-r10-multi-source.json")
    parser.add_argument("--out-report", default="scripts/data/enrichment/enrichment-r10-report.md")
    parser.add_argument("--skip-network", action="store_true")
    parser.add_argument("--max-nominatim", type=int, default=45)
    args = parser.parse_args()

    result, report_md = run_enrichment(
        snapshot_path=args.snapshot,
        telemetry_path=args.telemetry,
        repo_root=args.repo_root,
        cache_dir=args.cache_dir,
        skip_network=args.skip_network,
        max_nominatim=args.max_nominatim,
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
                "totalLocations": result["totalLocations"],
                "locationsUpdated": result["locationsUpdated"],
                "fieldsToCreateTotal": result["fieldsToCreateTotal"],
                "conflicts": len(result["conflicts"]),
                "outJson": args.out_json,
                "outReport": args.out_report,
            },
            ensure_ascii=False,
        )
    )


if __name__ == "__main__":
    main()
