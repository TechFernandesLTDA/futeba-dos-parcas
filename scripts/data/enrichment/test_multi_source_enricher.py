#!/usr/bin/env python3
"""Unit tests for the R11 multi-source venue enrichment engine."""

import json
import os
import struct
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(__file__))
import multi_source_enricher as enricher  # noqa: E402


def _make_png_bytes(width: int, height: int, pad_bytes: int = 9000) -> bytes:
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + ihdr + (b"\x00" * pad_bytes)


class TestMultiSourceEnricher(unittest.TestCase):
    def test_uf_to_timezone(self):
        self.assertEqual(enricher.infer_timezone_from_uf("pr"), "America/Sao_Paulo")
        self.assertEqual(enricher.infer_timezone_from_uf("MS"), "America/Cuiaba")
        self.assertEqual(enricher.infer_timezone_from_uf("AM"), "America/Manaus")
        self.assertEqual(enricher.infer_timezone_from_uf("PA"), "America/Belem")
        self.assertIsNone(enricher.infer_timezone_from_uf("XX"))

    def test_parse_hours_string_to_by_day(self):
        ot, ct, by_day = enricher.parse_hours_string_to_by_day("seg-sab 08:00-23:00")
        self.assertEqual(ot, "08:00")
        self.assertEqual(ct, "23:00")
        self.assertFalse(by_day["mon"]["closed"])
        self.assertTrue(by_day["sun"]["closed"])

        ot2, ct2, by_day2 = enricher.parse_hours_string_to_by_day("Mo-Fr 09:00-22:00; Sa 08:00-18:00")
        self.assertEqual(ot2, "09:00")
        self.assertEqual(ct2, "22:00")
        self.assertEqual(by_day2["sat"]["close"], "18:00")
        self.assertTrue(by_day2["sun"]["closed"])

    def test_phone_normalization_and_canonical_equality(self):
        landline = enricher.normalize_br_phone("41 3308-2044")
        self.assertEqual(landline["display"], "(41) 3308-2044")
        self.assertFalse(landline["is_mobile"])

        mobile = enricher.normalize_br_phone("+55-41-98403-9747")
        self.assertEqual(mobile["display"], "(41) 98403-9747")
        self.assertTrue(mobile["is_mobile"])
        self.assertEqual(
            enricher.phone_canonical_digits("(41) 98403-9747"),
            enricher.phone_canonical_digits("+55 41 98403-9747"),
        )
        self.assertIsNone(enricher.normalize_br_phone("12345"))

    def test_brazil_coord_validation_and_image_dimension_parsing(self):
        self.assertTrue(enricher.is_valid_brazil_coord(-25.43, -49.27))
        self.assertFalse(enricher.is_valid_brazil_coord(0.0, 0.0))
        self.assertFalse(enricher.is_valid_brazil_coord(40.7, -74.0))
        self.assertFalse(enricher.is_valid_brazil_coord(float("nan"), -49.27))

        png_big = _make_png_bytes(800, 600)
        self.assertEqual(enricher.parse_image_dimensions(png_big), (800, 600))
        self.assertFalse(enricher.is_candidate_image_url_clean("https://example.com/favicon.ico"))
        self.assertFalse(enricher.is_candidate_image_url_clean("https://example.com/logo-arena.png"))
        self.assertTrue(enricher.is_candidate_image_url_clean("https://example.com/quadra-1.jpg"))

    def test_verify_image_url_checks_http_200_and_dimensions(self):
        cache: dict = {}
        png_ok = _make_png_bytes(640, 480)

        class _FakeResp:
            def __init__(self, status, headers, body, url):
                self.status = status
                self.headers = headers
                self._body = body
                self._url = url

            def read(self, _n=-1):
                return self._body

            def geturl(self):
                return self._url

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

        with mock.patch("urllib.request.urlopen", return_value=_FakeResp(200, {"Content-Type": "image/png"}, png_ok, "https://cdn.example.com/quadra.png")):
            res = enricher.verify_image_url("https://cdn.example.com/quadra.png", cache, skip_network=False)
            self.assertTrue(res["ok"])
            self.assertEqual(res["width"], 640)

        png_tiny = _make_png_bytes(64, 64, pad_bytes=9000)
        with mock.patch("urllib.request.urlopen", return_value=_FakeResp(200, {"Content-Type": "image/png"}, png_tiny, "https://cdn.example.com/tiny.png")):
            res_tiny = enricher.verify_image_url("https://cdn.example.com/tiny.png", cache, skip_network=False)
            self.assertFalse(res_tiny["ok"])
            self.assertIn("bad_dimensions", res_tiny["reason"])

    def test_extract_website_signals_jsonld_whatsapp_and_coverage(self):
        html = """
        <html>
          <head>
            <meta property="og:image" content="https://arenacuritiba.com.br/fotos/campo.jpg" />
            <script type="application/ld+json">
              {"@context":"https://schema.org","@graph":[{"@type":"SportsActivityLocation","telephone":"+55 41 99999-1111","geo":{"latitude":-25.43,"longitude":-49.27},"openingHoursSpecification":[{"dayOfWeek":["Monday","Tuesday"],"opens":"08:00","closes":"23:00"}]}]}
            </script>
          </head>
          <body>
            <p>Temos quadra coberta de grama sintética com estacionamento e vestiário!</p>
            <a href="https://wa.me/5541988887777">WhatsApp</a>
            <a href="https://instagram.com/arena_curitiba">Instagram</a>
          </body>
        </html>
        """
        sig = enricher.extract_website_signals(html, "https://arenacuritiba.com.br")
        self.assertEqual(sig["phone"], "+55 41 99999-1111")
        self.assertEqual(sig["whatsapp"], "5541988887777")
        self.assertEqual(sig["instagram"], "@arena_curitiba")
        self.assertTrue(sig["has_covered_field"])
        self.assertEqual(sig["rain_policy"], "COVERED")
        self.assertIn("parking", sig["amenities"])
        self.assertIn("synthetic_grass", sig["surfaces"])
        self.assertIn("rain_policy", sig["evidence"])
        self.assertEqual(sig["opening_hours_by_day"]["mon"]["open"], "08:00")
        self.assertTrue(sig["opening_hours_by_day"]["sun"]["closed"])
        self.assertEqual(sig["photo_candidates"][0]["url"], "https://arenacuritiba.com.br/fotos/campo.jpg")

    def test_outdoor_rain_policy_requires_literal_evidence(self):
        html_with_policy = "<p>Em caso de chuva, garantimos reagendamento gratuito em até 30 dias.</p>"
        sig1 = enricher.extract_website_signals(html_with_policy, "https://example.com")
        self.assertEqual(sig1["rain_policy"], "FREE_RESCHEDULE")
        self.assertIn("reagendamento", sig1["evidence"]["rain_policy"].lower())

        html_without_policy = "<p>Quadra descoberta de grama sintética para locação.</p>"
        sig2 = enricher.extract_website_signals(html_without_policy, "https://example.com")
        self.assertNotIn("rain_policy", sig2)

    def test_non_court_covered_and_non_court_surfaces_are_ignored(self):
        html = """
        <html><body>
          <p>Espaço completo com piscina fechada e coberta, área coberta para eventos, deck de madeira e cimento.</p>
          <p>Nossa grama sintética é muito melhor que grama natural, além de contar com vestiários e duchas.</p>
        </body></html>
        """
        sig = enricher.extract_website_signals(html, "https://example.com")
        self.assertNotIn("rain_policy", sig)
        self.assertNotIn("has_covered_field", sig)
        self.assertEqual(sig.get("surfaces"), ["synthetic_grass"])

        desc = enricher.compose_factual_description(
            {
                "name": "Arena Clean",
                "city": "Curitiba",
                "state": "PR",
                "amenities": ["locker_room", "shower"],
            },
            [],
            [],
        )
        self.assertEqual(desc.count("vestiários"), 1)
        self.assertIn("duchas", desc)

        for key in ("synthetic_grass", "natural_grass", "wood", "sand", "concrete", "multisport"):
            self.assertEqual(enricher.normalize_surface(key), key)

    def test_compose_factual_description_strictly_verified(self):
        desc = enricher.compose_factual_description(
            {
                "name": "Arena Teste",
                "neighborhood": "Batel",
                "city": "Curitiba",
                "state": "PR",
                "active_field_surfaces": ["synthetic_grass"],
                "has_covered_field": True,
                "amenities": ["parking", "shower"],
                "opening_time": "08:00",
                "closing_time": "22:00",
            },
            [{"id": "f1", "data": {"type": "SOCIETY"}}],
            [],
        )
        self.assertIn("Arena Teste", desc)
        self.assertIn("Batel", desc)
        self.assertIn("grama sintética", desc)
        self.assertIn("estrutura coberta", desc)
        self.assertIn("08:00 às 22:00", desc)

    def test_run_enrichment_is_non_destructive_and_tracks_provenance(self):
        with tempfile.TemporaryDirectory() as tmp:
            snapshot_path = os.path.join(tmp, "snap.json")
            telemetry_path = os.path.join(tmp, "tele.json")
            cache_dir = os.path.join(tmp, "cache")
            os.makedirs(cache_dir, exist_ok=True)

            with open(os.path.join(cache_dir, "cep_cache.json"), "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "80010000": {
                            "source": "brasilapi_cep_v2",
                            "cep": "80010000",
                            "street": "Rua XV",
                            "neighborhood": "Centro",
                            "city": "Curitiba",
                            "state": "PR",
                            "latitude": -25.429,
                            "longitude": -49.271,
                        }
                    },
                    f,
                )

            with open(snapshot_path, "w", encoding="utf-8") as f:
                json.dump(
                    [
                        {
                            "id": "loc_owner_1",
                            "data": {
                                "name": "Arena Owner Preservada",
                                "description": "Quadra coberta oficial no centro de Curitiba com vestiario.",
                                "address": "Rua XV, 100",
                                "city": "Curitiba",
                                "state": "PR",
                                "cep": "80010-000",
                                "phone": "(41) 3308-2044",
                                "photo_url": "https://example.com/arena.jpg",
                                "amenities": ["parking", "shower"],
                                "is_verified": True,
                                "is_active": True,
                                "opening_time": "09:00",
                                "closing_time": "22:00",
                                "operating_days": [1, 2, 3, 4, 5, 6],
                            },
                            "fields": [
                                {"id": "f1", "data": {"hourly_price": 180, "surface": "Grama Sintetica", "is_covered": True}}
                            ],
                        }
                    ],
                    f,
                )

            with open(telemetry_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "byLocation": {
                            "loc_owner_1": {
                                "gpsCheckinReliability": 0.92,
                                "recommendedCheckinMethod": "GPS",
                                "ratingPitch": 4.8,
                            }
                        }
                    },
                    f,
                )

            repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../.."))
            res, report_md = enricher.run_enrichment(
                snapshot_path=snapshot_path,
                telemetry_path=telemetry_path,
                repo_root=repo_root,
                cache_dir=cache_dir,
                skip_network=True,
            )

            self.assertEqual(res["totalLocations"], 1)
            plan = res["plans"][0]
            patch = plan["patch"]
            self.assertNotIn("phone", patch)
            self.assertEqual(patch["time_zone"], "America/Sao_Paulo")
            # Generic CEP ending in 000 must NOT stamp low-precision BrasilAPI centroid!
            self.assertNotIn("latitude", patch)
            self.assertTrue(patch["has_covered_field"])
            self.assertEqual(patch["rain_policy"], "COVERED")
            self.assertEqual(patch["gps_checkin_reliability"], 0.92)
            self.assertEqual(patch["rating_pitch"], 4.8)
            self.assertIn("external_data", patch)
            self.assertIn("Multi-Source Venue Enrichment Report (R11)", report_md)

    def test_locked_fields_and_centroid_upgrade_and_dedup_proposals(self):
        with tempfile.TemporaryDirectory() as tmp:
            snapshot_path = os.path.join(tmp, "snap.json")
            telemetry_path = os.path.join(tmp, "tele.json")
            cache_dir = os.path.join(tmp, "cache")
            os.makedirs(cache_dir, exist_ok=True)

            with open(os.path.join(cache_dir, "website_cache_v2.json"), "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "https://arenacentroid.com.br": {
                            "source_url": "https://arenacentroid.com.br",
                            "phone": "(41) 99123-4567",
                            "latitude": -25.441234,
                            "longitude": -49.281234,
                            "evidence": {"geolocation": "JSON-LD geo"},
                            "photo_candidates": [],
                        }
                    },
                    f,
                )

            with open(snapshot_path, "w", encoding="utf-8") as f:
                json.dump(
                    [
                        {
                            "id": "loc_locked",
                            "data": {
                                "name": "Arena Locked",
                                "city": "Curitiba",
                                "state": "PR",
                                "locked": True,
                                "is_active": True,
                                "phone": "(41) 3333-1111",
                                "website": "https://arenacentroid.com.br",
                            },
                            "fields": [],
                        },
                        {
                            "id": "loc_centroid",
                            "data": {
                                "name": "Arena Centroid",
                                "address": "Rua das Flores, 100 - Curitiba - PR",
                                "street": "Rua das Flores",
                                "number": "100",
                                "city": "Curitiba",
                                "state": "PR",
                                "cep": "80020-000",
                                "latitude": -25.42778,
                                "longitude": -49.27306,
                                "phone": "(41) 3322-1100",
                                "website": "https://arenacentroid.com.br",
                                "is_active": True,
                                "external_data": {
                                    "field_provenance": {
                                        "latitude": {"source": "brasilapi_cep_v2", "ref": "cep:80020000"}
                                    }
                                },
                            },
                            "fields": [{"id": "f1", "data": {"type": "AREIA", "surface": None}}],
                        },
                        {
                            "id": "loc_dup_1",
                            "data": {
                                "name": "South Seven Society",
                                "street": "Avenida Cavalhada",
                                "city": "Porto Alegre",
                                "state": "RS",
                                "phone": "(51) 3261-7777",
                                "is_active": True,
                                "profile_completeness_score": 60,
                            },
                            "fields": [{"id": "f1", "data": {"type": "SOCIETY"}}],
                        },
                        {
                            "id": "loc_dup_2",
                            "data": {
                                "name": "Sul Sete Society",
                                "street": "Avenida Cavalhada",
                                "city": "Porto Alegre",
                                "state": "RS",
                                "is_active": True,
                                "profile_completeness_score": 50,
                            },
                            "fields": [{"id": "f1", "data": {"type": "SOCIETY"}}],
                        },
                    ],
                    f,
                )
            with open(telemetry_path, "w", encoding="utf-8") as f:
                json.dump({"byLocation": {}}, f)

            repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../.."))
            res, _ = enricher.run_enrichment(
                snapshot_path=snapshot_path,
                telemetry_path=telemetry_path,
                repo_root=repo_root,
                cache_dir=cache_dir,
                skip_network=True,
            )
            by_id = {p["locationId"]: p for p in res["plans"]}

            # Locked doc must NOT patch phone, whatsapp, description, or coordinates
            locked_patch = by_id["loc_locked"]["patch"]
            self.assertNotIn("whatsapp", locked_patch)
            self.assertNotIn("description", locked_patch)
            self.assertNotIn("latitude", locked_patch)

            # Centroid doc MUST upgrade coordinates from exact website JSON-LD geo,
            # promote landline->mobile conflict to whatsapp, patch AREIA->sand, compose description
            cent_plan = by_id["loc_centroid"]
            self.assertTrue(cent_plan["coordUpgraded"])
            self.assertEqual(cent_plan["patch"]["latitude"], -25.441234)
            self.assertEqual(cent_plan["patch"]["whatsapp"], "(41) 99123-4567")
            self.assertEqual(cent_plan["fieldPatches"][0]["patch"]["surface"], "sand")
            self.assertIn("Arena Centroid", cent_plan["patch"]["description"])

            # Semantic duplicate detected safely
            self.assertEqual(len(res["dedupProposals"]), 1)
            self.assertEqual(res["dedupProposals"][0]["duplicateLocationId"], "loc_dup_2")
            self.assertEqual(res["dedupProposals"][0]["canonicalLocationId"], "loc_dup_1")

    def test_non_brt_timezone_override_and_curated_unimported(self):
        with tempfile.TemporaryDirectory() as tmp:
            snapshot_path = os.path.join(tmp, "snap.json")
            telemetry_path = os.path.join(tmp, "tele.json")
            cache_dir = os.path.join(tmp, "cache")
            os.makedirs(cache_dir, exist_ok=True)
            fake_repo = os.path.join(tmp, "repo")
            os.makedirs(os.path.join(fake_repo, "scripts/data"), exist_ok=True)

            with open(os.path.join(fake_repo, "scripts/data/venues-manaus.json"), "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "cidade": "Manaus",
                        "rodada": 10,
                        "gerado_em": "2026-12-11",
                        "venues": [
                            {
                                "nome": "Arena Manaus Nova",
                                "endereco": {"rua": "Av. Djalma Batista", "numero": "100", "bairro": "Chapada", "cidade": "Manaus", "uf": "AM", "cep": "69050-010"},
                                "telefone": "(92) 99123-4567",
                                "tipo_piso": "grama sintética",
                                "detalhe_quadras": "quadra coberta de society",
                                "qtd_quadras": None,
                                "horarios": {"segunda": "08:00-22:00", "terca": "08:00-22:00"},
                                "fontes": [{"url": "https://example.com", "dado": "teste"}],
                                "confidence": "alta",
                                "comentarios": [],
                                "fotos": [],
                            }
                        ],
                    },
                    f,
                )

            with open(snapshot_path, "w", encoding="utf-8") as f:
                json.dump([], f)
            with open(telemetry_path, "w", encoding="utf-8") as f:
                json.dump({"byLocation": {}}, f)

            res, _ = enricher.run_enrichment(
                snapshot_path=snapshot_path,
                telemetry_path=telemetry_path,
                repo_root=fake_repo,
                cache_dir=cache_dir,
                skip_network=True,
                include_curated_unimported=True,
            )
            self.assertEqual(res["totalLocations"], 1)
            plan = res["plans"][0]
            self.assertTrue(plan["isCuratedPreImport"])
            self.assertEqual(plan["patch"]["time_zone"], "America/Manaus")
            self.assertEqual(len(plan["fieldsToCreate"]), 1)
            self.assertEqual(plan["fieldsToCreate"][0]["surface"], "synthetic_grass")
            self.assertTrue(plan["fieldsToCreate"][0]["is_covered"])
            self.assertEqual(plan["patch"]["rain_policy"], "COVERED")


if __name__ == "__main__":
    unittest.main()
