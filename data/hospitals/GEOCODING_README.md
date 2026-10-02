# Hospital coordinate enrichment

The pipeline never edits the two raw source files or the canonical combined
directory. It produces a new enriched directory after coordinates pass the
automatic threshold or manual review.

## Files

- `prepare_geocoding_queue.py` creates `geocoding_queue.jsonl`.
- `geocode_facilities.py` queries an approved/self-hosted
  Nominatim-compatible endpoint and checkpoints every facility.
- `geocoding_accepted.jsonl` contains high-confidence coordinates.
- `geocoding_manual_review.jsonl` contains ambiguous candidates.
- `geocoding_unresolved.jsonl` contains facilities without a useful match.
- `apply_geocoding_results.py` creates
  `bangladesh_healthcare_facilities_geocoded.json`.

## Run

PowerShell example using a self-hosted or contractually approved endpoint:

```powershell
$env:GEOCODER_BASE_URL = "https://your-geocoder.example/nominatim"
$env:GEOCODER_USER_AGENT = "RoktoBondhuHospitalDirectory/1.0 (your-real-contact@example.com)"

# Test five blood-bank records first.
python data/hospitals/geocode_facilities.py --priority 1 --max 5 --delay 1

# Continue priorities 1-3 after inspecting the test output.
python data/hospitals/geocode_facilities.py --priority 3 --delay 1

# Create a separate enriched canonical file.
python data/hospitals/apply_geocoding_results.py
```

The public `nominatim.openstreetmap.org` endpoint is deliberately blocked for
this bulk dataset. Checkpointing makes interrupted runs resumable and prevents
repeat requests for already processed facilities.

## Acceptance rules

- Confidence `>= 0.90`, with no district mismatch: automatically accepted.
- Confidence `0.65-0.8999`: manual review.
- Confidence below `0.65` or no result: unresolved.
- A detected district mismatch caps confidence below automatic acceptance.

Before production import, manually inspect high-value blood banks and major
hospitals even when automatically accepted. Coordinates with `street`, `area`,
or `administrative` precision must not be presented as exact entrances.
