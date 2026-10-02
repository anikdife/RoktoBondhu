"""Resumable server-side geocoder for the prepared facility queue.

Requires GEOCODER_BASE_URL. Public nominatim.openstreetmap.org is rejected
because this dataset constitutes bulk geocoding under OSMF policy.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import time
import unicodedata
import urllib.parse
import urllib.request
from difflib import SequenceMatcher
from pathlib import Path


ROOT = Path(__file__).resolve().parent
QUEUE = ROOT / "geocoding_queue.jsonl"
CHECKPOINT = ROOT / "geocoding_checkpoint.jsonl"
ACCEPTED = ROOT / "geocoding_accepted.jsonl"
REVIEW = ROOT / "geocoding_manual_review.jsonl"
UNRESOLVED = ROOT / "geocoding_unresolved.jsonl"


def norm(value):
    value = unicodedata.normalize("NFKC", str(value or "")).casefold().replace("&", " and ")
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9\u0980-\u09ff]+", " ", value)).strip()


def similarity(a, b):
    a, b = norm(a), norm(b)
    if not a or not b:
        return 0.0
    seq = SequenceMatcher(None, a, b).ratio()
    aa, bb = set(a.split()), set(b.split())
    return max(seq, len(aa & bb) / max(1, len(aa | bb)))


def address_value(address, *keys):
    for key in keys:
        if address.get(key):
            return address[key]
    return None


def score_candidate(item, candidate):
    address = candidate.get("address") or {}
    district = address_value(address, "state_district", "district", "county", "city")
    upazila = address_value(address, "municipality", "town", "suburb", "city_district", "county")
    expected = item["expected"]
    name_score = max([similarity(item["display_name"], candidate.get("display_name"))] +
                     [similarity(alias, candidate.get("display_name")) for alias in item.get("aliases", [])])
    address_score = similarity(expected.get("address"), candidate.get("display_name"))
    district_score = similarity(expected.get("district"), district)
    upazila_score = similarity(expected.get("upazila"), upazila)
    score = 0.45 * name_score + 0.15 * address_score + 0.25 * district_score + 0.15 * upazila_score
    district_mismatch = bool(expected.get("district") and district and district_score < 0.55)
    if district_mismatch:
        score = min(score, 0.49)
    return round(score, 4), {
        "name": round(name_score, 4), "address": round(address_score, 4),
        "district": round(district_score, 4), "upazila": round(upazila_score, 4),
        "district_mismatch": district_mismatch,
    }


def precision(candidate):
    result_type = candidate.get("type")
    osm_type = candidate.get("osm_type")
    if result_type == "entrance": return "entrance"
    if osm_type == "way" or result_type in {"hospital", "clinic", "doctors", "blood_bank"}: return "building_or_poi"
    if result_type in {"house", "building"}: return "building"
    if result_type in {"road", "residential"}: return "street"
    if result_type in {"suburb", "neighbourhood", "village", "town"}: return "area"
    return "administrative"


def fetch(base_url, query, user_agent):
    params = urllib.parse.urlencode({"q": query, "format": "jsonv2", "addressdetails": 1,
                                    "limit": 5, "countrycodes": "bd", "accept-language": "en,bn"})
    request = urllib.request.Request(base_url.rstrip("/") + "/search?" + params,
                                     headers={"User-Agent": user_agent})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def append(path, value):
    with path.open("a", encoding="utf-8", newline="\n") as output:
        output.write(json.dumps(value, ensure_ascii=False, separators=(",", ":")) + "\n")


def completed_ids():
    if not CHECKPOINT.exists(): return set()
    with CHECKPOINT.open(encoding="utf-8") as source:
        return {json.loads(line)["facility_id"] for line in source if line.strip()}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--max", type=int, default=0, help="Maximum new facilities; 0 means all")
    parser.add_argument("--priority", type=int, default=4, help="Highest numerical priority to process")
    parser.add_argument("--delay", type=float, default=1.0)
    args = parser.parse_args()
    base_url = os.environ.get("GEOCODER_BASE_URL", "").strip()
    if not base_url:
        raise SystemExit("Set GEOCODER_BASE_URL to an approved commercial or self-hosted Nominatim-compatible endpoint.")
    if "nominatim.openstreetmap.org" in base_url.casefold():
        raise SystemExit("Public Nominatim is intentionally blocked for this bulk dataset. Use an approved provider or self-hosted endpoint.")
    user_agent = os.environ.get("GEOCODER_USER_AGENT", "RoktoBondhuHospitalDirectory/1.0 (admin@rokto.invalid)")
    done, processed = completed_ids(), 0
    with QUEUE.open(encoding="utf-8") as source:
        for line in source:
            item = json.loads(line)
            if item["facility_id"] in done or item["priority"] > args.priority:
                continue
            best, attempted = None, []
            for query in item["queries"]:
                candidates = fetch(base_url, query, user_agent)
                attempted.append({"query": query, "candidate_count": len(candidates)})
                for candidate in candidates:
                    score, components = score_candidate(item, candidate)
                    result = {"score": score, "score_components": components, "query": query,
                              "candidate": candidate}
                    if best is None or score > best["score"]: best = result
                if best and best["score"] >= 0.90:
                    break
                time.sleep(args.delay)
            status = "unresolved"
            if best:
                if best["score"] >= 0.90 and not best["score_components"]["district_mismatch"]:
                    status = "accepted"
                elif best["score"] >= 0.65:
                    status = "manual_review"
            record = {"facility_id": item["facility_id"], "status": status,
                      "provider": base_url, "attempted": attempted, "best": best,
                      "processed_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
            append(CHECKPOINT, record)
            if status == "accepted":
                candidate = best["candidate"]
                append(ACCEPTED, {
                    "facility_id": item["facility_id"], "latitude": float(candidate["lat"]),
                    "longitude": float(candidate["lon"]), "precision": precision(candidate),
                    "confidence": best["score"], "provider": base_url,
                    "provider_place_id": f"osm:{candidate.get('osm_type')}:{candidate.get('osm_id')}",
                    "query_used": best["query"], "matched_address": candidate.get("display_name"),
                    "manually_verified": False, "verified_by": None, "verified_at": None,
                })
            elif status == "manual_review": append(REVIEW, record)
            else: append(UNRESOLVED, record)
            processed += 1
            if args.max and processed >= args.max: break
            time.sleep(args.delay)
    print(json.dumps({"processed": processed, "checkpoint": str(CHECKPOINT)}, indent=2))


if __name__ == "__main__":
    main()
