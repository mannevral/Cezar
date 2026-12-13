import unittest

import build_catalog


class CatalogBuilderTests(unittest.TestCase):
    def test_phone_is_not_dropped_when_specs_are_missing(self):
        record = {
            "brand": {"name": "Apple", "slug": "apple"},
            "name": "iPhone 11",
            "slug": "iphone-11",
            "release_date": "2026-01-01",
            "display": {},
        }
        device = build_catalog.convert(record, "apple", 2019, "iphone-11")
        self.assertIsNotNone(device)
        self.assertEqual(device["year"], 2019)
        self.assertEqual(device["displayInches"], 0.0)
        self.assertEqual(device["resolution"], "Нет данных")
        self.assertEqual(device["batteryMah"], 0)
        self.assertIn("release_date источника: 2026", device["notes"])

    def test_nanoreview_overrides_techapi_specs_but_not_curated_year(self):
        techapi = {
            "id": "apple-iphone-11", "brand": "Apple", "name": "iPhone 11",
            "year": 2026, "displayInches": 6.1, "batteryMah": 3110,
            "sources": ["TechAPI"],
        }
        nano = {
            "id": "apple-iphone-11", "brand": "Apple", "name": "iPhone 11",
            "year": 2019, "displayInches": 6.06, "batteryMah": 3100,
            "nrScore": 82, "sources": ["NanoReview"],
        }
        merged = build_catalog.merge_nanoreview_device(techapi, nano)
        self.assertEqual(merged["year"], 2019)
        self.assertEqual(merged["displayInches"], 6.06)
        self.assertEqual(merged["batteryMah"], 3100)
        self.assertEqual(merged["nrScore"], 82)
        self.assertIn("NanoReview", merged["sources"])
        self.assertIn("использован NanoReview", merged["notes"])

    def test_nanoreview_processor_list_preserves_curated_cpu_gpu_details(self):
        base = [{
            "name": "Snapdragon 8 Elite", "vendor": "Qualcomm", "nm": 3,
            "cores": 8, "cpu": "Oryon CPU", "gpu": "Adreno 830",
            "year": 2024, "classIndex": 100, "note": "Кураторские сведения",
        }]
        nano = [{
            "name": "Qualcomm Snapdragon 8 Elite", "vendor": "Qualcomm", "nm": 0,
            "cores": 0, "cpu": "Нет данных", "gpu": "Нет данных",
            "year": 0, "classIndex": 0, "note": "AnTuTu: 3 000 000",
        }]
        merged = build_catalog.merge_soc_catalog(base, nano)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["cores"], 8)
        self.assertEqual(merged[0]["cpu"], "Oryon CPU")
        self.assertEqual(merged[0]["classIndex"], 100)
        self.assertIn("AnTuTu", merged[0]["note"])

    def test_techapi_records_keep_unknown_year_and_specs(self):
        record = {
            "brand": "Test", "name": "Phone X", "slug": "phone-x",
            "display": {"size_inch": 6.5},
            "battery_mah": 5000,
        }
        device = build_catalog.convert(record, "test", 0, "phone-x")
        self.assertEqual(device["year"], 0)
        self.assertEqual(device["displayInches"], 6.5)
        self.assertEqual(device["batteryMah"], 5000)
        self.assertEqual(device["resolution"], "Нет данных")
        self.assertEqual(device["weightG"], 0)


if __name__ == "__main__":
    unittest.main()
