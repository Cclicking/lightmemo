import csv
import gzip
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from generate_tfda_asset import main


class TfdaImportTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.csv = Path(directory.name) / "20_2.csv"
        self.output = self.csv.with_suffix(".tsv.gz")

    def write(self, rows):
        with self.csv.open("w", newline="", encoding="utf-8-sig") as handle:
            writer = csv.writer(handle)
            writer.writerow(["整合編號", "樣品名稱", "樣品英文名稱", "俗名", "內容物描述",
                             "分析項", "含量單位", "每100克含量", "每單位含量"])
            for code, nutrient, unit, value in rows:
                writer.writerow([code, "雞蛋麵", "Egg, noodle", "蛋麵", "樣品狀態:乾麵條(麵粉)",
                                 nutrient, unit, value, 999])

    def test_zip_and_csv_group_by_sample_and_keep_zeroes_and_state(self):
        rows = [(code, field, unit, value)
                for field, unit, value in [("粗脂肪", "g", 0), ("粗蛋白", "g", 10),
                                           ("總碳水化合物", "g", 70), ("修正熱量", "kcal", 318)]
                for code in "GFEDCBA"]
        rows += [(code, "熱量", "kcal", value) for code, value in zip("ABCDEF", [" 320", "321", "", "NaN", -1, "Tr"])]
        self.write(rows)
        archive = self.csv.with_suffix(".zip")
        with ZipFile(archive, "w") as package:
            package.write(self.csv, self.csv.name)
        main(archive, self.output)
        with gzip.open(self.output, "rt", encoding="utf-8") as handle:
            records = list(csv.DictReader(handle, delimiter="\t"))
        self.assertEqual([r["sample_id"] for r in records], ["A", "B"])
        self.assertEqual(list(records[0].values()), ["A", "雞蛋麵", "Egg, noodle", "320", "10", "70", "0", "蛋麵", "干制"])
        first = self.output.read_bytes()
        self.write(reversed(rows))
        main(self.csv, self.output)
        self.assertEqual(first, self.output.read_bytes())

    def test_duplicate_nutrients_and_wrong_units_are_rejected(self):
        self.write([("A", "熱量", "kcal", 100)] * 2)
        with self.assertRaisesRegex(ValueError, "conflicting"):
            main(self.csv, self.output)
        self.write([("A", "熱量", "kJ", 100)])
        with self.assertRaisesRegex(ValueError, "unit"):
            main(self.csv, self.output)
        self.assertFalse(self.output.exists())
