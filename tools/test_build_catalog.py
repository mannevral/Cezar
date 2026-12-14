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

    def test_same_marketed_model_with_different_chipsets_and_resolution_is_merged(self):
        base = {"soc": "Exynos 2400", "displayInches": 6.2, "resolution": "2340x1080"}
        other = {"soc": "Snapdragon 8 Gen 3", "displayInches": 6.2, "resolution": "2400x1080"}
        self.assertTrue(build_catalog.compatible_variants(base, other))
        self.assertTrue(build_catalog.compatible_model_variants(base, other))

    def test_nested_techapi_variant_paths_are_recognized(self):
        path = "data/smartphone/samsung/2025/galaxy-a17-5g-8gb-ram-128gb/samsung-galaxy-a17-5g-8gb-ram-128gb-8gb-128gb-5g.json"
        self.assertIsNotNone(build_catalog.PATH_RE.search(path))


    def test_storage_and_sim_skus_merge_into_one_phone_with_memory_options(self):
        base = {
            "id": "samsung-galaxy-s25-128gb",
            "brand": "Samsung",
            "name": "SM-S931B Galaxy S25 5G Global Dual SIM TD-LTE 128GB",
            "year": 2025,
            "soc": "Snapdragon 8 Elite",
            "displayInches": 6.2,
            "resolution": "2340x1080",
            "batteryMah": 4000,
            "weightG": 162,
            "ramGb": [12],
            "storageGb": [128],
            "sources": ["TechAPI"],
        }
        second = dict(base)
        second.update({
            "id": "samsung-galaxy-s25-256gb",
            "name": "Samsung SM-S931B Galaxy S25 5G 256GB (Samsung Paradigm)",
            "storageGb": [256],
            "sources": ["GSMArena"],
        })
        third = dict(base)
        third.update({
            "id": "samsung-galaxy-s25-dual-sim-512gb",
            "name": "Galaxy S25 5G Dual SIM TD-LTE US 512GB",
            "storageGb": [512],
            "sources": ["NanoReview"],
            "nrScore": 88,
        })

        merged, collapsed = build_catalog.merge_device_variants([base, second, third])

        self.assertEqual(collapsed, 2)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["storageGb"], [128, 256, 512])
        self.assertEqual(merged[0]["ramGb"], [12])
        self.assertIn("NanoReview", merged[0]["sources"])
        self.assertEqual(merged[0]["nrScore"], 88)

    def test_plus_model_stays_separate_but_chipset_editions_merge(self):
        common = {
            "brand": "Samsung",
            "year": 2024,
            "displayInches": 6.2,
            "resolution": "2340x1080",
            "batteryMah": 4000,
            "weightG": 170,
            "ramGb": [8],
            "storageGb": [128],
            "sources": ["TechAPI"],
        }
        regular = dict(common, id="s24-exynos", name="Galaxy S24 5G Global 128GB", soc="Exynos 2400")
        snapdragon = dict(common, id="s24-snapdragon", name="SM-S921U Galaxy S24 5G UW US 128GB", soc="Snapdragon 8 Gen 3")
        plus = dict(common, id="s24-plus", name="Galaxy S24+ 5G Global 128GB", soc="Exynos 2400")

        merged, collapsed = build_catalog.merge_device_variants([regular, snapdragon, plus])

        self.assertEqual(collapsed, 1)
        self.assertEqual(len(merged), 2)
        self.assertTrue(any("Snapdragon" in str(d.get("soc")) or "Exynos" in str(d.get("soc")) for d in merged))

    def test_colour_suffixes_merge_but_model_suffixes_do_not(self):
        common = {
            "brand": "Google",
            "year": 2024,
            "soc": "Tensor G4",
            "displayInches": 6.3,
            "resolution": "2424x1080",
            "batteryMah": 4700,
            "weightG": 198,
            "ramGb": [12],
            "storageGb": [128],
            "sources": ["TechAPI"],
        }
        obsidian = dict(common, id="pixel-9-obsidian", name="Pixel 9 Obsidian")
        hazel = dict(common, id="pixel-9-hazel", name="Pixel 9 Hazel", storageGb=[256])

        merged, collapsed = build_catalog.merge_device_variants([obsidian, hazel])

        self.assertEqual(collapsed, 1)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["storageGb"], [128, 256])


    def test_single_token_model_names_merge_sku_and_chipset_variants(self):
        p60_a = {
            "id": "huawei-p60", "brand": "Huawei", "name": "P60",
            "soc": "Snapdragon 8 Plus Gen 1", "displayInches": 6.67,
            "resolution": "2700x1220", "ramGb": [8], "storageGb": [128],
        }
        p60_b = dict(p60_a, id="huawei-p60-kirin", soc="Kirin 9000",
                     ramGb=[8], storageGb=[256])
        merged, collapsed = build_catalog.merge_device_variants([p60_a, p60_b])
        self.assertEqual(collapsed, 1)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["storageGb"], [128, 256])

    def test_apple_5g_suffix_is_not_a_separate_model(self):
        a = {"brand": "Apple", "name": "iPhone 16e"}
        b = {"brand": "Apple", "name": "iPhone 16e 5G"}
        self.assertEqual(build_catalog.variant_model_name(a), build_catalog.variant_model_name(b))

    def test_same_phone_variants_merge_across_source_year_folders(self):
        base = {
            "id": "samsung-a17-2025", "brand": "Samsung",
            "name": "Galaxy A17 5G 6GB RAM 128GB Black",
            "year": 2025, "soc": "Exynos 1330", "displayInches": 6.7,
            "resolution": "2340x1080", "batteryMah": 5000,
            "ramGb": [6], "storageGb": [128], "sources": ["TechAPI"],
        }
        mirrored = dict(base, id="samsung-a17-2026", year=2026,
                        name="Galaxy A17 5G 8GB RAM 256GB Blue",
                        ramGb=[8], storageGb=[256], sources=["TechAPI mirror"])
        merged, collapsed = build_catalog.merge_device_variants([base, mirrored])
        self.assertEqual(collapsed, 1)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["ramGb"], [6, 8])
        self.assertEqual(merged[0]["storageGb"], [128, 256])

    def test_4g_and_5g_are_distinct_market_models(self):
        common = {
            "brand": "Xiaomi", "year": 2025, "soc": "Snapdragon 7s Gen 2",
            "displayInches": 6.7, "resolution": "2400x1080",
            "batteryMah": 5000, "weightG": 190,
        }
        four_g = dict(common, id="redmi-note-14-pro-4g", name="Redmi Note 14 Pro 4G")
        five_g = dict(common, id="redmi-note-14-pro-5g", name="Redmi Note 14 Pro 5G")
        merged, collapsed = build_catalog.merge_device_variants([four_g, five_g])
        self.assertEqual(collapsed, 0)
        self.assertEqual(len(merged), 2)

    def test_sparse_sku_rows_merge_when_canonical_model_name_matches(self):
        base = {
            "id": "asus-rog-phone-9-256", "brand": "ASUS",
            "name": "ROG Phone 9 12GB RAM 256GB Black",
            "year": 2024, "ramGb": [12], "storageGb": [256],
        }
        variant = {
            "id": "asus-rog-phone-9-512", "brand": "ASUS",
            "name": "ROG Phone 9 16GB RAM 512GB White",
            "year": 2024, "ramGb": [16], "storageGb": [512],
        }
        merged, collapsed = build_catalog.merge_device_variants([base, variant])
        self.assertEqual(collapsed, 1)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["ramGb"], [12, 16])
        self.assertEqual(merged[0]["storageGb"], [256, 512])


if __name__ == "__main__":
    unittest.main()
