"""Apply accepted coordinates to a new enriched directory, never the source."""

import json
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "bangladesh_healthcare_facilities.json"
RESULTS = ROOT / "geocoding_accepted.jsonl"
OUTPUT = ROOT / "bangladesh_healthcare_facilities_geocoded.json"


def main():
    if not RESULTS.exists():
        raise SystemExit("No accepted geocoding results exist yet.")
    accepted = {}
    with RESULTS.open(encoding="utf-8") as source:
        for line in source:
            if line.strip():
                value = json.loads(line)
                accepted[value["facility_id"]] = value
    document = json.loads(SOURCE.read_text(encoding="utf-8"))
    applied = 0
    for facility in document["facilities"]:
        result = accepted.get(facility["id"])
        if not result: continue
        facility["geospatial"].update({
            "latitude": result["latitude"], "longitude": result["longitude"],
            "geohash": None, "provider": result["provider"],
            "provider_place_id": result["provider_place_id"], "precision": result["precision"],
            "confidence": result["confidence"], "coordinate_source": "automated_geocoding",
            "query_used": result["query_used"], "matched_address": result["matched_address"],
            "manually_verified": result["manually_verified"], "verified_by": result["verified_by"],
            "verified_at": result["verified_at"],
        })
        applied += 1
    document["dataset"]["generated_at"] = datetime.now(timezone.utc).isoformat()
    document["dataset"]["geocoded_facility_count"] = applied
    OUTPUT.write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"applied": applied, "output": str(OUTPUT)}, indent=2))


if __name__ == "__main__":
    main()
