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


    def test_storage_and_sim_skus_collapse_to_one_canonical_phone(self):
        six_gb = {
            "brand": "samsung", "name": "Samsung Galaxy A17 5G",
            "slug": "samsung-galaxy-a17-5g-6gb-128gb-5g",
            "ram_gb": 6, "storage_options_gb": [128],
            "soc": "exynos-1330", "display": {"size_inch": 6.7, "resolution": "1080x2340"},
        }
        eight_gb = {
            "brand": "samsung", "name": "Samsung Galaxy A17 5G (8GB RAM + 128GB)",
            "slug": "samsung-galaxy-a17-5g-8gb-ram-128gb",
            "ram_gb": 8, "storage_options_gb": [128],
            "soc": "exynos-1330", "display": {"size_inch": 6.7, "resolution": "1080x2340"},
        }
        a = build_catalog.convert(six_gb, "samsung", 2025, six_gb["slug"])
        b = build_catalog.convert(eight_gb, "samsung", 2025, eight_gb["slug"])
        self.assertEqual(a["id"], b["id"])
        self.assertEqual(a["name"], "Galaxy A17 5G")
        merged = build_catalog.merge_techapi_variants(a, b)
        self.assertEqual(merged["ramGb"], [6, 8])
        self.assertEqual(merged["storageGb"], [128])

    def test_apple_region_and_storage_skus_share_one_model(self):
        us = "Apple iPhone 16e 5G A3212 Dual SIM TD-LTE US 128GB (Apple iPhone 17,5)"
        global_model = "Apple iPhone 16e 5G A3409 Global Dual SIM TD-LTE 256GB"
        a = build_catalog.canonical_model_name(us, "apple")
        b = build_catalog.canonical_model_name(global_model, "apple")
        self.assertEqual(a, "iPhone 16e")
        self.assertEqual(a, b)
        self.assertEqual(build_catalog.canonical_device_id("apple", a), build_catalog.canonical_device_id("apple", b))

    def test_real_model_differences_are_not_stripped(self):
        self.assertNotEqual(
            build_catalog.canonical_model_name("Xiaomi Redmi Note 14 Pro 4G", "xiaomi"),
            build_catalog.canonical_model_name("Xiaomi Redmi Note 14 Pro 5G", "xiaomi"),
        )
        self.assertNotEqual(
            build_catalog.canonical_model_name("ASUS ROG Phone 9", "asus"),
            build_catalog.canonical_model_name("ASUS ROG Phone 9 Pro", "asus"),
        )
        self.assertNotEqual(
            build_catalog.canonical_model_name("Samsung Galaxy S25", "samsung"),
            build_catalog.canonical_model_name("Samsung Galaxy S25 Ultra", "samsung"),
        )

    def test_hardware_distinct_regional_versions_are_not_merged(self):
        base = {"soc": "Exynos 1330", "displayInches": 6.7, "resolution": "2340x1080"}
        other = {"soc": "Snapdragon 7s Gen 2", "displayInches": 6.7, "resolution": "2340x1080"}
        self.assertFalse(build_catalog.compatible_model_variants(base, other))

    def test_nested_techapi_variant_paths_are_recognized(self):
        path = "data/smartphone/samsung/2025/galaxy-a17-5g-8gb-ram-128gb/samsung-galaxy-a17-5g-8gb-ram-128gb-8gb-128gb-5g.json"
        self.assertIsNotNone(build_catalog.PATH_RE.search(path))


if __name__ == "__main__":
    unittest.main()
