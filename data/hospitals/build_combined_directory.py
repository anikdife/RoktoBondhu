"""Build the canonical RoktoBondhu Bangladesh healthcare-facility directory.

Source JSON files are immutable.  This script normalizes them into facility
entities, preserving registrations and provenance while merging only strong,
explainable matches.
"""

from __future__ import annotations

import hashlib
import json
import re
import unicodedata
from collections import Counter, defaultdict
from datetime import datetime, timezone
from difflib import SequenceMatcher
from pathlib import Path


ROOT = Path(__file__).resolve().parent
GOVERNMENT = ROOT / "bangladesh_government_hospitals_seed.json"
PRIVATE = ROOT / "private_hospital_raw.json"
OUTPUT = ROOT / "bangladesh_healthcare_facilities.json"


ADMIN_ALIASES = {
    "chittagong": "chattogram", "comilla": "cumilla", "jessore": "jashore",
    "barisal": "barishal", "bogra": "bogura", "coxs bazar": "cox's bazar",
    "cox bazar": "cox's bazar", "chapai nababganj": "chapai nawabganj",
}


def clean(value):
    if value is None:
        return None
    value = unicodedata.normalize("NFKC", str(value)).replace("\u00a0", " ")
    value = re.sub(r"\s+", " ", value).strip(" ,.;\t\r\n")
    return value or None


def normalized(value):
    value = clean(value) or ""
    value = value.casefold().replace("&", " and ").replace("$", " and ")
    value = re.sub(r"\b(pvt|private|limited|ltd)\b", " ", value)
    value = re.sub(r"[^a-z0-9\u0980-\u09ff]+", " ", value)
    value = re.sub(r"\s+", " ", value).strip()
    return ADMIN_ALIASES.get(value, value)


def canonical_admin(value):
    value = clean(value)
    if not value:
        return None
    key = ADMIN_ALIASES.get(normalized(value), normalized(value))
    return " ".join(part.capitalize() for part in key.split())


def stable_id(*parts):
    digest = hashlib.sha1("|".join(normalized(p) for p in parts).encode()).hexdigest()[:16]
    return f"fac-bd-{digest}"


def facility_type(value, category=None):
    key = normalized(value)
    category_key = normalized(category)
    if "blood bank" in key:
        return "blood_bank"
    if "diagnostic" in key:
        if "dental" in category_key:
            return "dental_clinic"
        if "medical checkup" in category_key:
            return "medical_checkup_center"
        return "diagnostic_center"
    if "hospital clinic" in key:
        if "medical college" in category_key:
            return "medical_college_hospital"
        if "dental college" in category_key:
            return "dental_college_hospital"
        return "clinic" if category_key == "clinic" else "hospital"
    return key.replace(" ", "_") or "healthcare_facility"


def name_similarity(a, b):
    a, b = normalized(a), normalized(b)
    if not a or not b:
        return 0.0
    seq = SequenceMatcher(None, a, b).ratio()
    aa, bb = set(a.split()), set(b.split())
    jac = len(aa & bb) / max(1, len(aa | bb))
    return max(seq, jac)


def private_clusters(rows):
    """Cluster registrations only when identity and location agree strongly."""
    groups = defaultdict(list)
    for row in rows:
        key = (normalized(row.get("district")), normalized(row.get("upazila")))
        groups[key].append(row)

    clusters = []
    for rows_in_area in groups.values():
        buckets = []
        address_index = defaultdict(set)
        name_index = defaultdict(set)
        for row in rows_in_area:
            row_name = row.get("organization_name")
            row_address = normalized(row.get("address"))
            row_name_key = normalized(row_name)
            chosen = None
            chosen_score = 0.0
            candidates = address_index.get(row_address, set()) | name_index.get(row_name_key, set())
            for bucket_index in candidates:
                bucket = buckets[bucket_index]
                name_score = name_similarity(row_name, bucket[0].get("organization_name"))
                address_score = name_similarity(row.get("address"), bucket[0].get("address"))
                exact_address = row_address and row_address == normalized(bucket[0].get("address"))
                exact_name = row_name_key == normalized(bucket[0].get("organization_name"))
                strong = (exact_address and name_score >= 0.76) or (exact_name and address_score >= 0.78)
                if strong and name_score + address_score > chosen_score:
                    chosen, chosen_score = bucket_index, name_score + address_score
            if chosen is None:
                buckets.append([row])
                chosen = len(buckets) - 1
            else:
                buckets[chosen].append(row)
            if row_address:
                address_index[row_address].add(chosen)
            if row_name_key:
                name_index[row_name_key].add(chosen)
        clusters.extend(buckets)
    return clusters


def private_facility(cluster):
    primary = sorted(cluster, key=lambda r: ("Hospital" not in (r.get("facility_category") or ""), r["sl"]))[0]
    names = []
    for row in cluster:
        name = clean(row.get("organization_name"))
        if name and name.casefold() not in {n.casefold() for n in names}:
            names.append(name)
    types = sorted({facility_type(r.get("facility_type"), r.get("facility_category")) for r in cluster})
    district = canonical_admin(primary.get("district"))
    upazila = canonical_admin(primary.get("upazila"))
    address = clean(primary.get("address"))
    display = names[0] if names else "Unnamed healthcare facility"
    fid = stable_id(display, district, upazila, address)
    registrations = []
    sources = []
    for row in sorted(cluster, key=lambda r: r["sl"]):
        registrations.append({
            "authority": "DGHS",
            "registration_number": row["reg_code"],
            "registered_activity": facility_type(row.get("facility_type"), row.get("facility_category")),
            "category": clean(row.get("facility_category")),
            "status": "unknown_requires_reverification",
            "issued_at": None, "valid_until": None, "last_checked_at": None,
            "source_id": "private-hospital-registry-raw",
        })
        sources.append({
            "source_id": "private-hospital-registry-raw",
            "source_type": "government_registry_export",
            "source_record_id": row["reg_code"], "source_row": row["sl"],
            "source_date": None, "imported_at": None,
            "raw_name": row.get("organization_name"), "raw_address": row.get("address"),
        })
    return {
        "id": fid, "parent_organization_id": None,
        "names": {"official_en": display, "official_bn": None, "display_name": display,
                  "short_name": None, "aliases_en": names[1:], "aliases_bn": []},
        "classification": {"ownership": "private", "facility_types": types, "care_level": None,
                           "specialties": [], "services": [], "accepts_emergency": None,
                           "has_blood_bank": True if "blood_bank" in types else None},
        "capacity": {"bed_count": None, "icu_bed_count": None,
                     "blood_storage_capacity": None, "source_date": None},
        "location": {"division": None, "division_code": None, "district": district,
                     "district_code": None, "upazila": upazila, "upazila_code": None,
                     "city_corporation": None, "thana": None, "union_or_ward": None,
                     "area": None, "address_en": address, "address_bn": None,
                     "landmark_en": None, "landmark_bn": None, "postal_code": None},
        "geospatial": {"latitude": None, "longitude": None, "geohash": None,
                       "coordinate_source": None, "accuracy": None, "verified_at": None},
        "contact": {"phones": [], "emergency_phone": None, "blood_bank_phone": None,
                    "emails": [], "website": None},
        "registrations": registrations,
        "verification": {"identity_status": "source_imported", "location_status": "unverified",
                         "contact_status": "unverified", "licence_status": "unverified",
                         "reviewed_by": None, "reviewed_at": None},
        "lifecycle": {"operational_status": "unknown", "opened_at": None, "closed_at": None},
        "search": {"normalized_name": normalized(display), "normalized_address": normalized(address),
                   "tokens": sorted(set(normalized(" ".join(names + [address or "", district or "", upazila or ""])).split())),
                   "phonetic_aliases": []},
        "provenance": {"sources": sources,
                       "merge_confidence": 1.0 if len(cluster) == 1 else 0.9,
                       "merge_method": "single_registration" if len(cluster) == 1 else "strong_name_and_address_match",
                       "import_notes": ["Registry inclusion does not confirm current operation or licence validity."]},
    }


def government_facility(source):
    f = json.loads(json.dumps(source))
    loc, names = f.get("location", {}), f.get("names", {})
    old_type = f.get("classification", {}).get("facility_type")
    licensing = f.pop("licensing", {}) or {}
    registrations = []
    number = licensing.get("license_registration_number")
    if number:
        registrations.append({
            "authority": "DGHS", "registration_number": number,
            "registered_activity": old_type, "category": None,
            "status": licensing.get("current_license_status") or "unknown",
            "issued_at": None, "valid_until": licensing.get("latest_valid_until_in_sources"),
            "last_checked_at": None, "source_id": "government-hospitals-seed",
            "events": licensing.get("events", []),
        })
    identifiers = f.pop("government_identifiers", {}) or {}
    display = names.get("official_en") or names.get("official_bn") or "Unnamed healthcare facility"
    f["parent_organization_id"] = None
    names.update({"display_name": display})
    classification = f.setdefault("classification", {})
    classification["facility_types"] = [classification.pop("facility_type")] if old_type else []
    classification.setdefault("specialties", [])
    classification.setdefault("accepts_emergency", None)
    classification.setdefault("has_blood_bank", None)
    cap = f.setdefault("capacity", {})
    cap["source_date"] = cap.pop("bed_count_source_date", None)
    cap.setdefault("icu_bed_count", None); cap.setdefault("blood_storage_capacity", None)
    loc["upazila"] = loc.pop("upazila_or_city_corporation", None)
    for key in ("division_code", "district_code", "upazila_code", "city_corporation", "union_or_ward"):
        loc.setdefault(key, None)
    geo = f.setdefault("geospatial", {})
    geo["verified_at"] = geo.pop("coordinate_verified_at", None)
    geo.setdefault("geohash", None); geo.setdefault("accuracy", None)
    f["registrations"] = registrations
    f["identifiers"] = {"dghs_facility_code": identifiers.get("dghs_facility_code"),
                        "other_codes": identifiers.get("other_codes", [])}
    old_verify = f.get("verification", {})
    f["verification"] = {
        "identity_status": old_verify.get("status", "source_imported"),
        "location_status": "verified" if old_verify.get("location_verified") else "unverified",
        "contact_status": "verified" if old_verify.get("contact_verified") else "unverified",
        "licence_status": licensing.get("current_license_status") or "not_applicable_or_unknown",
        "reviewed_by": old_verify.get("verified_by"),
        "reviewed_at": old_verify.get("last_reviewed_at") or old_verify.get("verified_at"),
    }
    lifecycle = f.get("lifecycle", {})
    lifecycle["operational_status"] = lifecycle.pop("status", "unknown")
    lifecycle.setdefault("opened_at", None); lifecycle.setdefault("closed_at", None)
    f["search"] = {"normalized_name": normalized(display),
                   "normalized_address": normalized(loc.get("address_en") or loc.get("address_bn")),
                   "tokens": sorted(set(normalized(" ".join(filter(None, [display, loc.get("district"), loc.get("upazila"), loc.get("address_en")]))).split())),
                   "phonetic_aliases": []}
    provenance = f.setdefault("provenance", {})
    for src in provenance.get("sources", []):
        src.setdefault("source_id", "government-hospitals-seed")
        src.setdefault("source_type", "government_document")
    provenance.setdefault("merge_confidence", 1.0)
    provenance.setdefault("merge_method", "preserved_government_seed_record")
    return f


def merge_exact_private_into_government(government, private):
    index = defaultdict(list)
    for i, f in enumerate(government):
        key = (f["search"]["normalized_name"], normalized(f["location"].get("district")))
        if all(key):
            index[key].append(i)
    private_key_counts = Counter(
        (p["search"]["normalized_name"], normalized(p["location"].get("district")))
        for p in private
    )
    kept = []
    merged = 0
    for p in private:
        key = (p["search"]["normalized_name"], normalized(p["location"].get("district")))
        matches = index.get(key, [])
        if len(matches) != 1 or private_key_counts[key] != 1:
            kept.append(p)
            continue
        g = government[matches[0]]
        if g["classification"].get("ownership") != "private":
            kept.append(p)
            continue
        g["registrations"].extend(p["registrations"])
        g["classification"]["facility_types"] = sorted(set(g["classification"]["facility_types"] + p["classification"]["facility_types"]))
        g["provenance"]["sources"].extend(p["provenance"]["sources"])
        g["provenance"]["merge_confidence"] = 0.95
        g["provenance"]["merge_method"] = "exact_normalized_name_and_district"
        if not g["location"].get("address_en"):
            g["location"]["address_en"] = p["location"].get("address_en")
            g["location"]["upazila"] = p["location"].get("upazila")
        merged += 1
    return government + kept, merged


def main():
    gov_source = json.loads(GOVERNMENT.read_text(encoding="utf-8"))
    private_rows = json.loads(PRIVATE.read_text(encoding="utf-8"))
    clusters = private_clusters(private_rows)
    government = [government_facility(x) for x in gov_source["facilities"]]
    private = [private_facility(x) for x in clusters]
    facilities, cross_merged = merge_exact_private_into_government(government, private)
    facilities.sort(key=lambda f: (normalized(f["location"].get("district")), f["search"]["normalized_name"], f["id"]))
    registrations = sum(len(f.get("registrations", [])) for f in facilities)
    ownership = Counter(f["classification"].get("ownership") or "unknown" for f in facilities)
    generated_at = datetime.now(timezone.utc).isoformat()
    output = {
        "schema_version": "2.0.0",
        "dataset": {
            "id": "bangladesh-healthcare-facilities",
            "title": "RoktoBondhu Bangladesh Healthcare Facility Directory",
            "description": "Canonical facility entities assembled from government hospital lists and private healthcare registration records.",
            "country_code": "BD", "default_language": "bn", "generated_at": generated_at,
            "facility_count": len(facilities), "registration_count": registrations,
            "source_record_count": len(gov_source["facilities"]) + len(private_rows),
            "verification_warning": "Source inclusion does not prove current operation, licensing, services, blood availability, or coordinates.",
            "null_policy": "Unknown scalar values are null; unknown multi-value fields are empty arrays.",
        },
        "source_datasets": [
            {"source_id": "government-hospitals-seed", "filename": GOVERNMENT.name,
             "record_count": len(gov_source["facilities"]), "source_documents": gov_source.get("source_documents", [])},
            {"source_id": "private-hospital-registry-raw", "filename": PRIVATE.name,
             "record_count": len(private_rows), "source_date": None,
             "note": "Registration rows; a physical facility may hold multiple registrations."},
        ],
        "facilities": facilities,
        "quality_control": {
            "private_registration_rows": len(private_rows), "private_entity_clusters": len(clusters),
            "private_rows_consolidated": len(private_rows) - len(clusters),
            "cross_source_exact_merges": cross_merged,
            "ownership_counts": dict(sorted(ownership.items())),
            "deduplication_policy": "Strong name+address within the same district/upazila; cross-source merge only for a unique exact normalized name+district private match.",
            "manual_review_required": True,
        },
    }
    OUTPUT.write_text(json.dumps(output, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({k: output["dataset"][k] for k in ("facility_count", "registration_count", "source_record_count")}, indent=2))
    print(json.dumps(output["quality_control"], indent=2))


if __name__ == "__main__":
    main()
