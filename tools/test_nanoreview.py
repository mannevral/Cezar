import unittest

import nanoreview


class NanoReviewPhoneParserTests(unittest.TestCase):
    def test_partial_phone_page_is_kept_and_year_is_labelled(self):
        text = """Apple iPhone 11 Specs
Screen size: 6.1 inches
Resolution: 1792 x 828 pixels
Release date: September 2019
Battery capacity: 3110 mAh
Chipset: Apple A13 Bionic
RAM: 4 GB
Storage: 64 GB / 128 GB
Display: IPS LCD
Main camera: 12 MP
NanoReview Score
"""
        device = nanoreview.parse_phone(text, "apple", "apple-iphone-11")
        self.assertIsNotNone(device)
        self.assertEqual(device["year"], 2019)
        self.assertEqual(device["displayInches"], 6.1)
        self.assertEqual(device["resolution"], "1792x828")
        self.assertEqual(device["batteryMah"], 3110)
        self.assertEqual(device["ramGb"], [4])
        self.assertEqual(device["storageGb"], [64, 128])
        self.assertEqual(device["soc"], "Apple A13 Bionic")

    def test_release_year_can_be_on_the_next_text_line(self):
        text = "Apple iPhone 11\nRelease date\nSeptember 2019"
        device = nanoreview.parse_phone(text, "apple", "apple-iphone-11")
        self.assertEqual(device["year"], 2019)

    def test_arbitrary_year_in_review_text_is_not_used(self):
        text = "Apple iPhone 11\nReview updated in 2026\nNo release date field"
        device = nanoreview.parse_phone(text, "apple", "apple-iphone-11")
        self.assertEqual(device["year"], 0)
        self.assertEqual(device["displayInches"], 0.0)
        self.assertEqual(device["batteryMah"], 0)

    def test_processor_row_without_benchmarks_is_still_collected(self):
        page = """<table><tr><td><a href="/en/soc/qualcomm-snapdragon-7-gen-4">Snapdragon 7 Gen 4</a></td><td>8 (1+3+4)</td></tr></table>"""
        rows = nanoreview.parse_soc_rows(page)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["name"], "Snapdragon 7 Gen 4")
        self.assertEqual(rows[0]["antutu"], 0)
        self.assertIsNone(rows[0]["rating"])
        self.assertEqual(rows[0]["cores"], 8)


if __name__ == "__main__":
    unittest.main()
