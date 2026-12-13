import unittest

import nanoreview


class NanoReviewParserTests(unittest.TestCase):
    def test_realistic_nanoreview_layout_extracts_scores_and_specs(self):
        page = """Vivo iQOO 16
6.85 inches
1440 x 3168 pixels
Refresh rate 165 Hz
8400 mAh
Weight 222.5 g
Review
Display
97
Camera
87*
Performance
98
Gaming
99
Battery
99*
Connectivity
92
Full specifications
Type AMOLED
Chipset Qualcomm Snapdragon 8 Elite Extreme Gen 6
RAM size 12 GB
Storage size 256 GB
Max rated brightness 2800 nits
Max charge power 100 W
Geekbench 6 (Single-Core)
3764
Geekbench 6 (Multi-Core)
11619
AnTuTu Benchmark 11
4689244
OS updates 5 years
IP69
Main camera
Lenses
1) Standard: 50 MP
2) Telephoto: 50 MP
3) Ultrawide: 50 MP
"""
        device = nanoreview.parse_phone(page, "iqoo", "vivo-iqoo-16")

        self.assertEqual(device["id"], "iqoo-16")
        self.assertEqual(device["brand"], "iQOO")
        self.assertEqual(device["name"], "iQOO 16")
        self.assertEqual(device["displayInches"], 6.85)
        self.assertEqual(device["refreshHz"], 165)
        self.assertEqual(device["batteryMah"], 8400)
        self.assertEqual(device["weightG"], 222)
        self.assertEqual(device["soc"], "Qualcomm Snapdragon 8 Elite Extreme Gen 6")
        self.assertEqual(device["ramGb"], [12])
        self.assertEqual(device["storageGb"], [256])
        self.assertEqual(device["panel"], "AMOLED")
        self.assertEqual(device["benchmarks"]["cameraScore"], "87")
        self.assertEqual(device["benchmarks"]["nanoReviewPerformance"], "98")
        self.assertEqual(device["antutu"], 4689244)
        self.assertEqual(device["geekbenchSingle"], 3764)
        self.assertEqual(device["geekbenchMulti"], 11619)
        self.assertEqual(device["updateYears"], 5)
        self.assertEqual(device["ip"], "IP69")

    def test_apple_page_title_is_normalized_to_canonical_model_name(self):
        page = """Apple iPhone 17e: specs, benchmarks, and user reviews
6.1 inches
1170 x 2532 pixels
Refresh rate 60 Hz
4005 mAh
Weight 169 grams
Announced March 2026
Review
Display 72
Camera 73*
Performance 94
Gaming 79
Battery 71
Connectivity 74
Full specifications
Type OLED
RAM size 8 GB
Storage size 256 GB
Max rated brightness 800 nits
Max charge power 25 W
Wireless charging 15 W
Waterproof IP68
OS updates 7 years
Geekbench 6 (Single-Core)
3595
Geekbench 6 (Multi-Core)
9245
AnTuTu Benchmark 11
2272175
Main camera
Standard: 48 MP
"""
        device = nanoreview.parse_phone(page, "apple", "apple-iphone-17e")
        self.assertEqual(device["brand"], "Apple")
        self.assertEqual(device["name"], "iPhone 17e")
        self.assertEqual(device["year"], 2026)
        self.assertEqual(device["ramGb"], [8])
        self.assertEqual(device["storageGb"], [256])
        self.assertEqual(device["benchmarks"]["cameraScore"], "73")
        self.assertEqual(device["benchmarks"]["cameraScoreApproximate"], "true")

    def test_device_without_year_is_kept(self):
        page = """Test Phone
6.7″
1080 x 2400
120 Hz
5000 mAh
Weight 190 g
Supported software updates until 2026
Review
Camera 85*
Performance 90
Full specifications
"""
        device = nanoreview.parse_phone(page, "testbrand", "test-phone")

        self.assertIsNotNone(device)
        self.assertEqual(device["year"], 0)
        self.assertEqual(device["displayInches"], 6.7)
        self.assertEqual(device["benchmarks"]["cameraScore"], "85")
        self.assertEqual(device["benchmarks"]["cameraScoreApproximate"], "true")
        self.assertEqual(device["benchmarks"]["nanoReviewPerformance"], "90")


    def test_phone_listing_extractor_has_no_twenty_page_cap(self):
        html = "".join(
            f'<a href="/en/phone/apple-iphone-{n}">Phone {n}</a>'
            for n in range(1, 36)
        )
        self.assertEqual(len(nanoreview._phone_slugs(html)), 35)

    def test_sitemap_extracts_only_phone_detail_urls(self):
        xml = """<urlset>
          <url><loc>https://nanoreview.net/en/phone/apple-iphone-17e</loc></url>
          <url><loc>https://nanoreview.net/en/article/example</loc></url>
          <url><loc>https://nanoreview.net/en/phone/samsung-galaxy-s26-ultra</loc></url>
        </urlset>"""
        locations = nanoreview._sitemap_locations(xml)
        phones = [
            loc for loc in locations
            if __import__("re").search(r"/en/phone/[a-z0-9-]+/?$", loc)
        ]
        self.assertEqual(len(phones), 2)

    def test_category_pagination_is_followed(self):
        first = (
            '<a href="/en/phone/apple-iphone-17e">iPhone</a>'
            '<a href="/en/phone-list/all-apple?page=2">Next</a>'
        )
        second = '<a href="/en/phone/apple-iphone-16e">iPhone 16e</a>'
        original_get, original_delay = nanoreview._get, nanoreview.DELAY
        try:
            nanoreview.DELAY = 0
            pages = {
                "https://nanoreview.net/en/phone-list/all-apple": first,
                "https://nanoreview.net/en/phone-list/all-apple?page=2": second,
            }
            nanoreview._get = lambda url: pages[url]
            slugs, page_count = nanoreview._category_pages(
                "https://nanoreview.net/en/phone-list/all-apple", lambda _url: True, lambda _msg: None
            )
        finally:
            nanoreview._get, nanoreview.DELAY = original_get, original_delay
        self.assertEqual(slugs, ["apple-iphone-17e", "apple-iphone-16e"])
        self.assertEqual(page_count, 2)

if __name__ == "__main__":
    unittest.main()
