"""Prepare a deterministic, priority-ordered geocoding queue.

No network calls are made. The canonical directory remains unchanged.
"""

from __future__ import annotations

import json
import re
import unicodedata
from pathlib import Path


ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "bangladesh_healthcare_facilities.json"
QUEUE = ROOT / "geocoding_queue.jsonl"
SUMMARY = ROOT / "geocoding_queue_summary.json"

PRIORITY = {
    "blood_bank": 1,
    "medical_college_hospital": 2,
    "dental_college_hospital": 2,
    "district_hospital": 2,
    "specialized_hospital": 2,
    "general_hospital": 2,
    "hospital": 3,
    "private_hospital": 3,
    "upazila_health_complex": 3,
    "trauma_center": 3,
    "clinic": 4,
    "private_clinic": 4,
    "specialized_clinic": 4,
    "medical_checkup_center": 5,
    "diagnostic_center": 6,
    "dental_clinic": 6,
}


def clean(value):
    if value is None:
        return None
    value = unicodedata.normalize("NFKC", str(value)).replace("\u00a0", " ")
    value = re.sub(r"\s+", " ", value).strip(" ,.;")
    return value or None


def query(*parts):
    seen, output = set(), []
    for part in parts:
        part = clean(part)
        if not part or part.casefold() in seen:
            continue
        seen.add(part.casefold())
        output.append(part)
    if "bangladesh" not in seen:
        output.append("Bangladesh")
    return ", ".join(output)


def priority_for(types):
    return min((PRIORITY.get(t, 7) for t in types), default=7)


def main():
    document = json.loads(SOURCE.read_text(encoding="utf-8"))
    rows = []
    for facility in document["facilities"]:
        geo = facility.get("geospatial") or {}
        if geo.get("latitude") is not None and geo.get("longitude") is not None:
            continue
        names, location = facility["names"], facility["location"]
        name = names.get("display_name") or names.get("official_en") or names.get("official_bn")
        address = location.get("address_en") or location.get("address_bn")
        upazila = location.get("upazila") or location.get("thana") or location.get("city_corporation")
        district = location.get("district")
        variants = []
        for candidate in (
            query(name, address, upazila, district),
            query(name, upazila, district),
            query(address, upazila, district) if address else None,
            query(name, district),
        ):
            if candidate and candidate not in variants:
                variants.append(candidate)
        types = facility["classification"].get("facility_types", [])
        rows.append({
            "facility_id": facility["id"],
            "priority": priority_for(types),
            "display_name": name,
            "aliases": names.get("aliases_en", []) + names.get("aliases_bn", []),
            "facility_types": types,
            "expected": {"country_code": "bd", "district": district, "upazila": upazila,
                         "address": address},
            "queries": variants,
        })
    rows.sort(key=lambda r: (r["priority"], r["expected"].get("district") or "", r["display_name"] or "", r["facility_id"]))
    with QUEUE.open("w", encoding="utf-8", newline="\n") as output:
        for row in rows:
            output.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
    counts = {str(level): sum(r["priority"] == level for r in rows) for level in range(1, 8)}
    summary = {
        "source": SOURCE.name,
        "queue": QUEUE.name,
        "queued_facilities": len(rows),
        "priority_counts": counts,
        "priority_meaning": {
            "1": "blood banks", "2": "major government/medical/specialized hospitals",
            "3": "hospitals, health complexes and trauma centres", "4": "clinics",
            "5": "medical checkup centres", "6": "diagnostic and dental centres",
            "7": "other healthcare facilities",
        },
    }
    SUMMARY.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
