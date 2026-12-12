#!/usr/bin/env python3
"""Unit tests for R11 deep venue enrichment & corrections engine."""

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import enrich_venues_r11 as r11  # noqa: E402


class TestEnrichVenuesR11(unittest.TestCase):
    def test_is_br_mobile_phone(self):
        self.assertTrue(r11.is_br_mobile_phone("(41) 99999-1234"))
        self.assertTrue(r11.is_br_mobile_phone("+55 11 98765-4321"))
        self.assertTrue(r11.is_br_mobile_phone("041 98888-7777"))
        self.assertFalse(r11.is_br_mobile_phone("(41) 3333-4444"))
        self.assertFalse(r11.is_br_mobile_phone("12345"))

    def test_derive_allowed_footwear_from_fields_and_surfaces(self):
        fw_soc = r11.derive_allowed_footwear(
            {"active_field_surfaces": ["synthetic_grass"]},
            [{"data": {"type": "SOCIETY", "is_active": True}}],
        )
        self.assertEqual(fw_soc, ["SOCIETY"])

        fw_mix = r11.derive_allowed_footwear(
            {},
            [
                {"data": {"type": "FUTSAL", "surface": "wood", "is_active": True}},
                {"data": {"type": "AREIA", "surface": "sand", "is_active": True}},
            ],
        )
        self.assertEqual(fw_mix, ["FUTSAL", "ANY"])

    def test_parse_street_number_and_extract_amenities(self):
        st, num = r11.parse_street_number_from_address("Rua das Flores, 450 - Batel - Curitiba")
        self.assertEqual(st, "Rua das Flores")
        self.assertEqual(num, "450")

        amenities = r11.extract_amenities_from_text_and_flags(
            {
                "name": "Ginásio Central",
                "description": "Quadra coberta com estacionamento, vestiário, churrasqueira e lanchonete.",
                "has_lighting": True,
            }
        )
        for expected in ("covered", "parking", "locker_room", "bbq", "bar", "lighting"):
            self.assertIn(expected, amenities)

    def test_run_r11_enrichment_non_destructive(self):
        with tempfile.TemporaryDirectory() as tmp:
            snap = os.path.join(tmp, "snap.json")
            cache_dir = os.path.join(tmp, "cache")
            with open(snap, "w", encoding="utf-8") as f:
                json.dump(
                    [
                        {
                            "id": "loc_r11_1",
                            "data": {
                                "name": "Arena Coberta Teste",
                                "description": "Quadra coberta de futsal com vestiário e estacionamento. Aberto 08:00-23:00.",
                                "address": "Av. Paulista, 1000 - Bela Vista",
                                "neighborhood": "Bela Vista",
                                "city": "São Paulo",
                                "state": "SP",
                                "phone": "(11) 99888-7766",
                                "latitude": -23.561,
                                "longitude": -46.655,
                            },
                            "fields": [{"id": "f1", "data": {"type": "FUTSAL", "is_active": True}}],
                        }
                    ],
                    f,
                )
            res, md = r11.run_r11_enrichment(snap, cache_dir, skip_network=True)
            self.assertEqual(res["locationsUpdated"], 1)
            plan = res["plans"][0]
            patch = plan["patch"]
            self.assertEqual(patch["whatsapp"], "(11) 99888-7766")
            self.assertEqual(patch["district"], "Bela Vista")
            self.assertEqual(patch["street"], "Av. Paulista")
            self.assertEqual(patch["number"], "1000")
            self.assertEqual(patch["allowed_footwear"], ["FUTSAL"])
            self.assertEqual(patch["rain_policy"], "COVERED")
            self.assertIn("parking", patch["amenities"])
            self.assertIn("mon", patch["opening_hours_by_day"])
            self.assertEqual(plan["fieldPatches"][0]["patch"]["surface"], "multisport")
            self.assertIn("Deep Venue Enrichment & Corrections Report (R11)", md)


if __name__ == "__main__":
    unittest.main()
