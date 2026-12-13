import unittest

import build_catalog


class BuildCatalogTests(unittest.TestCase):
    def test_nested_variant_path_is_included(self):
        path = "TechAPI-HEAD/data/smartphone/samsung/2025/galaxy-s25/galaxy-s25-12-256.json"
        match = build_catalog.PATH_RE.search(path)
        self.assertIsNotNone(match)
        self.assertEqual(match.groups(), ("samsung", "2025", "galaxy-s25", "galaxy-s25-12-256"))

    def test_unknown_release_year_path_is_supported(self):
        path = "TechAPI-HEAD/data/smartphone/apple/unknown/iphone-se.json"
        match = build_catalog.PATH_RE.search(path)
        self.assertIsNotNone(match)
        self.assertEqual(match.groups(), ("apple", "unknown", None, "iphone-se"))

    def test_direct_path_skus_use_base_model_slug_and_keep_soc_reference(self):
        record = {
            "slug": "galaxy-s25-12-256", "base_model_slug": "galaxy-s25",
            "name": "Galaxy S25", "brand": "samsung",
            "soc": "qualcomm-sm8750-snapdragon-8-elite",
        }
        device = build_catalog.convert(record, "samsung", 2025, "galaxy-s25-12-256")
        self.assertEqual(device["id"], "samsung-galaxy-s25")
        self.assertEqual(device["brand"], "Samsung")
        self.assertEqual(device["_socSlug"], "qualcomm-sm8750-snapdragon-8-elite")
    def test_mixed_source_records_keep_phones_and_reject_other_products(self):
        self.assertTrue(build_catalog.is_phone_record({"name": "Galaxy S25", "category": "smartphone"}))
        for record in (
            {"name": "Galaxy Watch 8", "category": "smartwatch"},
            {"name": "Sony Alpha Camera", "product_type": "camera"},
            {"name": "iPad Pro", "device_type": "tablet"},
            {"name": "Bluetooth Headphones"},
        ):
            self.assertFalse(build_catalog.is_phone_record(record))

    def test_variants_merge_memory_storage_and_sources(self):
        first = {
            "id": "samsung-galaxy-s25", "ramGb": [8], "storageGb": [128],
            "batteryMah": 4000, "sources": ["TechAPI"]
        }
        second = {
            "id": "samsung-galaxy-s25", "ramGb": [12], "storageGb": [256],
            "batteryMah": 0, "sources": ["NanoReview"]
        }
        merged = build_catalog.merge_variants(first, second)
        self.assertEqual(merged["ramGb"], [8, 12])
        self.assertEqual(merged["storageGb"], [128, 256])
        self.assertEqual(merged["batteryMah"], 4000)
        self.assertEqual(merged["sources"], ["TechAPI", "NanoReview"])

    def test_variant_merge_keeps_complementary_camera_modules(self):
        first = {
            "id": "phone", "cameras": ["Основная 50 МП"],
            "ramGb": [8], "storageGb": [128], "sources": ["TechAPI"]
        }
        second = {
            "id": "phone", "cameras": ["Ультраширокая 12 МП", "Основная 50 МП"],
            "ramGb": [12], "storageGb": [256], "sources": ["NanoReview"]
        }
        merged = build_catalog.merge_variants(first, second)
        self.assertEqual(merged["cameras"], ["Основная 50 МП", "Ультраширокая 12 МП"])
        self.assertEqual(merged["ramGb"], [8, 12])
        self.assertEqual(merged["storageGb"], [128, 256])

    def test_nanoreview_values_override_techapi_but_missing_values_fall_back(self):
        techapi = {
            "id": "phone", "year": 2025, "displayInches": 6.7,
            "refreshHz": 120, "batteryMah": 5000, "panel": "Нет данных",
            "sources": ["TechAPI"]
        }
        nano = {
            "id": "phone", "year": 0, "displayInches": 6.8,
            "refreshHz": 144, "batteryMah": 0, "panel": "AMOLED",
            "sources": ["NanoReview"]
        }
        merged = build_catalog.merge_nanoreview_device(techapi, nano)
        self.assertEqual(merged["displayInches"], 6.8)
        self.assertEqual(merged["refreshHz"], 144)
        self.assertEqual(merged["batteryMah"], 5000)
        self.assertEqual(merged["panel"], "AMOLED")
        self.assertEqual(merged["year"], 2025)
        self.assertEqual(merged["sources"], ["TechAPI", "NanoReview"])

    def test_conflicting_nanoreview_year_does_not_replace_curated_techapi_year(self):
        techapi = {"id": "phone", "year": 2019, "sources": ["TechAPI"]}
        nano = {"id": "phone", "year": 2026, "sources": ["NanoReview"]}
        merged = build_catalog.merge_nanoreview_device(techapi, nano)
        self.assertEqual(merged["year"], 2019)
        self.assertIn("NanoReview — 2026", merged.get("notes", ""))

    def test_nanoreview_confirmed_benchmark_overrides_techapi_estimate(self):
        techapi = {"id": "phone", "benchmarks": {
            "cameraScore": "80", "cameraScoreApproximate": "true"
        }}
        nano = {"id": "phone", "benchmarks": {
            "cameraScore": "91", "cameraScoreSource": "NanoReview"
        }}
        merged = build_catalog.merge_nanoreview_device(techapi, nano)
        self.assertEqual(merged["benchmarks"]["cameraScore"], "91")
        self.assertNotIn("cameraScoreApproximate", merged["benchmarks"])

    def test_nanoreview_estimate_does_not_override_confirmed_benchmark(self):
        techapi = {"id": "phone", "benchmarks": {"cameraScore": "88"}}
        nano = {"id": "phone", "benchmarks": {
            "cameraScore": "95", "cameraScoreApproximate": "true"
        }}
        merged = build_catalog.merge_nanoreview_device(techapi, nano)
        self.assertEqual(merged["benchmarks"]["cameraScore"], "88")
        self.assertNotIn("cameraScoreApproximate", merged["benchmarks"])

    def test_soc_records_are_imported_with_benchmarks(self):
        path = "TechAPI-HEAD/data/soc/qualcomm/2026/qualcomm-sm8975-snapdragon-8-elite-extreme-gen-6.json"
        match = build_catalog.SOC_PATH_RE.search(path)
        self.assertIsNotNone(match)
        self.assertEqual(match.groups(), ("qualcomm", "2026", "qualcomm-sm8975-snapdragon-8-elite-extreme-gen-6"))
        record = {
            "name": "Qualcomm Snapdragon 8 Elite Extreme Gen 6",
            "release_date": "2026-09-22",
            "process_nm": 2.0,
            "cpu_config": {"performance": 8, "efficiency": 0, "core_count": 8, "architecture": "Oryon"},
            "gpu_name": "Adreno 850",
            "gpu_clock_mhz": 1450,
            "geekbench_single": 3764,
            "geekbench_multi": 11619,
            "antutu_score": 4689244,
            "source_urls": ["https://example.com/spec"],
            "verified": True,
        }
        chip = build_catalog.convert_soc(record, "qualcomm", "2026", "snapdragon-8-elite-extreme-gen-6")
        self.assertEqual(chip["vendor"], "Qualcomm")
        self.assertEqual(chip["year"], 2026)
        self.assertEqual(chip["nm"], 2)
        self.assertEqual(chip["cores"], 8)
        self.assertEqual(chip["geekbenchSingle"], 3764)
        self.assertEqual(chip["geekbenchMulti"], 11619)
        self.assertEqual(chip["antutuScore"], 4689244)
        self.assertEqual(chip["sourceUrls"], ["https://example.com/spec"])

    def test_soc_names_match_with_or_without_vendor_prefix(self):
        self.assertEqual(
            build_catalog.normalize_soc_key("Qualcomm Snapdragon 8 Elite Gen 6"),
            build_catalog.normalize_soc_key("Snapdragon 8 Elite Gen 6"),
        )

    def test_curated_year_folder_wins_over_bad_release_date(self):
        record = {
            "name": "iPhone 11",
            "brand": "Apple",
            "release_date": "2026-12-01",
            "display": {"size_inch": 6.1, "resolution": "828x1792"},
            "battery_mah": 3110,
            "weight_g": 194
        }
        device = build_catalog.convert(record, "apple", 2019, "iphone-11")
        self.assertEqual(device["year"], 2019)


if __name__ == "__main__":
    unittest.main()
