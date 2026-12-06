#!/usr/bin/env python3
"""Unit tests for the multi-source venue enrichment engine."""

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import multi_source_enricher as enricher  # noqa: E402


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

    def test_extract_website_signals_jsonld_whatsapp_and_coverage(self):
        html = """
        <html>
          <head>
            <script type="application/ld+json">
              {"@type":"SportsActivityLocation","telephone":"+55 41 99999-1111","geo":{"latitude":-25.43,"longitude":-49.27},"openingHours":"Mo-Sa 08:00-23:00"}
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

    def test_run_enrichment_is_non_destructive_and_tracks_provenance(self):
        with tempfile.TemporaryDirectory() as tmp:
            snapshot_path = os.path.join(tmp, "snap.json")
            telemetry_path = os.path.join(tmp, "tele.json")
            cache_dir = os.path.join(tmp, "cache")
            os.makedirs(cache_dir, exist_ok=True)

            # Seed cache so offline test exercises website + cep reconciliation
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
                                "phone": "41999990000",  # existing owner phone MUST NOT be overwritten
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
            # Owner phone preserved (not in patch)
            self.assertNotIn("phone", patch)
            # Filled missing timezone, neighborhood, lat/lng, coverage, telemetry, completeness
            self.assertEqual(patch["time_zone"], "America/Sao_Paulo")
            self.assertEqual(patch["latitude"], -25.429)
            self.assertTrue(patch["has_covered_field"])
            self.assertEqual(patch["rain_policy"], "COVERED")
            self.assertEqual(patch["gps_checkin_reliability"], 0.92)
            self.assertEqual(patch["rating_pitch"], 4.8)
            self.assertGreaterEqual(patch["profile_completeness_score"], 85)
            self.assertTrue(patch["is_partner_verified"])
            self.assertIn("external_data", patch)
            self.assertIn("Multi-Source Venue Enrichment Report", report_md)


if __name__ == "__main__":
    unittest.main()
