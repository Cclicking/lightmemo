"""Convert TFDA dataset 8543 (long CSV, optionally zipped) to one row per sample."""

import argparse
import csv
import gzip
import io
import math
from contextlib import ExitStack
from pathlib import Path
from zipfile import ZipFile, is_zipfile


MACROS = {"熱量": "kcal", "粗蛋白": "g", "總碳水化合物": "g", "粗脂肪": "g"}
HEADER = ("sample_id", "name", "english_name", "calories_kcal", "protein_g", "carbs_g", "fat_g", "aliases", "state")
# Only use an explicit sample state, never infer preparation from lab processing.
STATES = {
    "生": "生", "未烹調": "生", "熟": "熟", "乾麵條": "干制", "濕麵條": "湿面",
    "乾貨": "干制", "果乾": "干制", "冷凍包裝": "冷冻", "去湯": "去汤",
}


def sample_state(description):
    if not description.startswith("樣品狀態:"):
        return ""
    status = description.removeprefix("樣品狀態:").split(";")[0].split(",")[0].split("(")[0].strip()
    return STATES.get(status, "")


def read_samples(source):
    samples = {}
    with ExitStack() as stack:
        if is_zipfile(source):
            archive = stack.enter_context(ZipFile(source))
            files = [name for name in archive.namelist() if name.lower().endswith(".csv")]
            if not files:
                raise ValueError("No CSV in TFDA archive")
            streams = (archive.open(name) for name in files)
        else:
            streams = [source.open("rb")]
        for stream in streams:
            with io.TextIOWrapper(stream, encoding="utf-8-sig", newline="") as handle:
                for row in csv.DictReader(handle):
                    field = row["分析項"].strip()
                    if field not in MACROS:
                        continue
                    key = row["整合編號"].strip()
                    names = tuple(" ".join(row[col].split()) for col in ("樣品名稱", "樣品英文名稱", "俗名"))
                    state = sample_state(row["內容物描述"])
                    previous, values = samples.setdefault(key, ((*names, state), {}))
                    if not key or not names[0] or (*names, state) != previous or field in values:
                        raise ValueError(f"Invalid or conflicting TFDA sample {key}: {field}")
                    if row["含量單位"].strip() != MACROS[field]:
                        raise ValueError(f"Unexpected unit for {key}: {field}")
                    values[field] = row["每100克含量"].strip()
    return samples


def complete(value):
    try:
        return math.isfinite(float(value)) and float(value) >= 0
    except ValueError:
        return False


def main(source, output):
    samples = read_samples(source)
    rows = []
    for key, ((name, english, aliases, state), values) in sorted(samples.items()):
        macros = [values.get(field, "") for field in MACROS]
        if all(complete(value) for value in macros):
            rows.append((key, name, english, *macros, aliases, state))
    if not rows:
        raise ValueError("No TFDA samples with complete macros")
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("wb") as raw, gzip.GzipFile(filename="", fileobj=raw, mode="wb", mtime=0) as target:
        for row in [HEADER, *rows]:
            target.write(("\t".join(row) + "\n").encode("utf-8"))
    print(f"{len(rows)} samples written, {len(samples) - len(rows)} incomplete")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    main(args.source, args.output)
