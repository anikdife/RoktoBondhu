package main

import (
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"strings"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

type facility struct {
	ID string `json:"id"`
	Parent *string `json:"parent_organization_id"`
	Names struct {
		OfficialEN *string `json:"official_en"`; OfficialBN *string `json:"official_bn"`
		Display string `json:"display_name"`; Short *string `json:"short_name"`
		AliasesEN []string `json:"aliases_en"`; AliasesBN []string `json:"aliases_bn"`
	} `json:"names"`
	Classification struct { Ownership *string `json:"ownership"`; Types []string `json:"facility_types"` } `json:"classification"`
	Location struct {
		Division *string `json:"division"`; District *string `json:"district"`; Upazila *string `json:"upazila"`
		Thana *string `json:"thana"`; Area *string `json:"area"`; AddressEN *string `json:"address_en"`
		AddressBN *string `json:"address_bn"`; Postal *string `json:"postal_code"`
	} `json:"location"`
	Geo struct {
		Latitude *float64 `json:"latitude"`; Longitude *float64 `json:"longitude"`
		Precision *string `json:"precision"`; Confidence *float64 `json:"confidence"`
		Source *string `json:"coordinate_source"`; Provider *string `json:"provider"`
		ProviderRef *string `json:"provider_place_id"`; Verified bool `json:"manually_verified"`
		VerifiedAt *string `json:"verified_at"`
	} `json:"geospatial"`
	Verification struct { Identity string `json:"identity_status"`; Licence string `json:"licence_status"` } `json:"verification"`
	Lifecycle struct { Status string `json:"operational_status"` } `json:"lifecycle"`
	Search struct { Name string `json:"normalized_name"`; Address string `json:"normalized_address"`; Tokens []string `json:"tokens"` } `json:"search"`
	Registrations []registration `json:"registrations"`
}

type registration struct {
	Authority string `json:"authority"`; Number string `json:"registration_number"`
	Activity *string `json:"registered_activity"`; Category *string `json:"category"`; Status *string `json:"status"`
	IssuedAt *string `json:"issued_at"`; ValidUntil *string `json:"valid_until"`; LastChecked *string `json:"last_checked_at"`
	SourceID *string `json:"source_id"`; Events json.RawMessage `json:"events"`
}

const facilitySQL = `INSERT INTO healthcare_facilities (
 id,parent_organization_id,display_name,official_name_en,official_name_bn,short_name,aliases_en,aliases_bn,
 ownership,facility_types,division,district,upazila,thana,area,address_en,address_bn,postal_code,location,
 coordinate_precision,coordinate_confidence,coordinate_source,coordinate_provider,coordinate_provider_ref,
 coordinate_verified,coordinate_verified_at,operational_status,identity_status,licence_status,
 normalized_search_text,source_record)
VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,
 CASE WHEN $19::double precision IS NULL OR $20::double precision IS NULL THEN NULL
 ELSE ST_SetSRID(ST_MakePoint($20,$19),4326)::geography END,
 $21,$22,$23,$24,$25,$26,$27::timestamptz,$28,$29,$30,$31,$32::jsonb)
ON CONFLICT (id) DO UPDATE SET
 display_name=EXCLUDED.display_name,official_name_en=EXCLUDED.official_name_en,official_name_bn=EXCLUDED.official_name_bn,
 short_name=EXCLUDED.short_name,aliases_en=EXCLUDED.aliases_en,aliases_bn=EXCLUDED.aliases_bn,
 ownership=EXCLUDED.ownership,facility_types=EXCLUDED.facility_types,division=EXCLUDED.division,
 district=EXCLUDED.district,upazila=EXCLUDED.upazila,thana=EXCLUDED.thana,area=EXCLUDED.area,
 address_en=EXCLUDED.address_en,address_bn=EXCLUDED.address_bn,postal_code=EXCLUDED.postal_code,
 location=COALESCE(EXCLUDED.location,healthcare_facilities.location),
 coordinate_precision=COALESCE(EXCLUDED.coordinate_precision,healthcare_facilities.coordinate_precision),
 coordinate_confidence=COALESCE(EXCLUDED.coordinate_confidence,healthcare_facilities.coordinate_confidence),
 coordinate_source=COALESCE(EXCLUDED.coordinate_source,healthcare_facilities.coordinate_source),
 coordinate_provider=COALESCE(EXCLUDED.coordinate_provider,healthcare_facilities.coordinate_provider),
 coordinate_provider_ref=COALESCE(EXCLUDED.coordinate_provider_ref,healthcare_facilities.coordinate_provider_ref),
 coordinate_verified=healthcare_facilities.coordinate_verified OR EXCLUDED.coordinate_verified,
 coordinate_verified_at=COALESCE(EXCLUDED.coordinate_verified_at,healthcare_facilities.coordinate_verified_at),
 operational_status=EXCLUDED.operational_status,identity_status=EXCLUDED.identity_status,
 licence_status=EXCLUDED.licence_status,normalized_search_text=EXCLUDED.normalized_search_text,
 source_record=EXCLUDED.source_record,updated_at=now()`

const registrationSQL = `INSERT INTO facility_registrations
 (facility_id,authority,registration_number,registered_activity,category,registration_status,issued_at,valid_until,last_checked_at,source_id,metadata)
VALUES ($1,$2,$3,$4,$5,$6,$7::date,$8::date,$9::timestamptz,$10,$11::jsonb)
ON CONFLICT (authority,registration_number) DO UPDATE SET facility_id=EXCLUDED.facility_id,
 registered_activity=EXCLUDED.registered_activity,category=EXCLUDED.category,
 registration_status=EXCLUDED.registration_status,issued_at=EXCLUDED.issued_at,
 valid_until=EXCLUDED.valid_until,last_checked_at=EXCLUDED.last_checked_at,
 source_id=EXCLUDED.source_id,metadata=EXCLUDED.metadata`

func main() {
	path := flag.String("file", "", "canonical directory JSON")
	batchSize := flag.Int("batch-size", 200, "facilities per transaction")
	flag.Parse()
	if *path == "" { fail(errors.New("--file is required")) }
	if *batchSize < 1 { fail(errors.New("--batch-size must be positive")) }
	databaseURL := os.Getenv("DATABASE_URL")
	if databaseURL == "" { fail(errors.New("DATABASE_URL is required")) }
	input, err := os.Open(*path); if err != nil { fail(err) }; defer input.Close()
	ctx := context.Background()
	pool, err := pgxpool.New(ctx, databaseURL); if err != nil { fail(err) }; defer pool.Close()
	if err := pool.Ping(ctx); err != nil { fail(err) }
	fc, rc, err := importJSON(ctx, pool, input, *batchSize); if err != nil { fail(err) }
	fmt.Printf("\nFacilities imported: %d\nRegistrations imported: %d\nImport completed\n", fc, rc)
}

func importJSON(ctx context.Context, pool *pgxpool.Pool, input io.Reader, batchSize int) (int, int, error) {
	decoder := json.NewDecoder(input)
	token, err := decoder.Token()
	if err != nil || token != json.Delim('{') { return 0, 0, errors.New("invalid root JSON object") }
	facilityCount, registrationCount := 0, 0
	for decoder.More() {
		keyToken, err := decoder.Token(); if err != nil { return facilityCount, registrationCount, err }
		if keyToken.(string) != "facilities" {
			var ignored json.RawMessage; if err := decoder.Decode(&ignored); err != nil { return facilityCount, registrationCount, err }; continue
		}
		arrayToken, err := decoder.Token()
		if err != nil || arrayToken != json.Delim('[') { return facilityCount, registrationCount, errors.New("facilities must be an array") }
		chunk := make([]json.RawMessage, 0, batchSize)
		for decoder.More() {
			var raw json.RawMessage; if err := decoder.Decode(&raw); err != nil { return facilityCount, registrationCount, err }
			chunk = append(chunk, raw)
			if len(chunk) == batchSize {
				rc, err := importChunk(ctx, pool, chunk); if err != nil { return facilityCount, registrationCount, err }
				facilityCount += len(chunk); registrationCount += rc; fmt.Printf("Imported %d facilities\r", facilityCount); chunk = chunk[:0]
			}
		}
		if len(chunk) > 0 {
			rc, err := importChunk(ctx, pool, chunk); if err != nil { return facilityCount, registrationCount, err }
			facilityCount += len(chunk); registrationCount += rc
		}
		if _, err := decoder.Token(); err != nil { return facilityCount, registrationCount, err }
	}
	return facilityCount, registrationCount, nil
}

func importChunk(ctx context.Context, pool *pgxpool.Pool, raws []json.RawMessage) (int, error) {
	tx, err := pool.BeginTx(ctx, pgx.TxOptions{}); if err != nil { return 0, err }; defer tx.Rollback(ctx)
	batch := &pgx.Batch{}; registrationCount := 0
	for _, raw := range raws {
		var f facility; if err := json.Unmarshal(raw, &f); err != nil { return 0, err }
		if f.ID == "" || f.Names.Display == "" { return 0, errors.New("facility missing id or display_name") }
		search := strings.TrimSpace(strings.Join(append([]string{f.Search.Name, f.Search.Address}, f.Search.Tokens...), " "))
		batch.Queue(facilitySQL, f.ID,f.Parent,f.Names.Display,f.Names.OfficialEN,f.Names.OfficialBN,f.Names.Short,
			f.Names.AliasesEN,f.Names.AliasesBN,f.Classification.Ownership,f.Classification.Types,
			f.Location.Division,f.Location.District,f.Location.Upazila,f.Location.Thana,f.Location.Area,
			f.Location.AddressEN,f.Location.AddressBN,f.Location.Postal,f.Geo.Latitude,f.Geo.Longitude,
			f.Geo.Precision,f.Geo.Confidence,f.Geo.Source,f.Geo.Provider,f.Geo.ProviderRef,f.Geo.Verified,
			f.Geo.VerifiedAt,valueOr(f.Lifecycle.Status,"unknown"),valueOr(f.Verification.Identity,"source_imported"),
			valueOr(f.Verification.Licence,"unverified"),search,string(raw))
		for _, r := range f.Registrations {
			if r.Authority == "" || r.Number == "" { continue }
			metadata := "{}"; if len(r.Events) > 0 && string(r.Events) != "null" { metadata = `{"events":` + string(r.Events) + `}` }
			batch.Queue(registrationSQL,f.ID,r.Authority,r.Number,r.Activity,r.Category,r.Status,r.IssuedAt,r.ValidUntil,r.LastChecked,r.SourceID,metadata)
			registrationCount++
		}
	}
	results := tx.SendBatch(ctx, batch); if err := results.Close(); err != nil { return 0, err }
	if err := tx.Commit(ctx); err != nil { return 0, err }
	return registrationCount, nil
}

func valueOr(value, fallback string) string { if value == "" { return fallback }; return value }
func fail(err error) { fmt.Fprintln(os.Stderr, "hospital import failed:", err); os.Exit(1) }
