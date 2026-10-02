package store

import "testing"

func TestCandidateConfidence(t *testing.T) {
	tests := []struct {
		name          string
		sources       map[string]int
		confirmations int
		want          float64
	}{
		{name: "approximate single", sources: map[string]int{"administrative_area_approximation": 1}, confirmations: 1, want: 0.25},
		{name: "OSM single", sources: map[string]int{"osm_user_selected": 1}, confirmations: 1, want: 0.60},
		{name: "GPS with confirmations", sources: map[string]int{"device_gps_confirmed": 1, "manual_map_pin": 2}, confirmations: 3, want: 0.86},
		{name: "confidence capped", sources: map[string]int{"facility_database": 10}, confirmations: 10, want: 0.98},
	}
	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			if got := candidateConfidence(test.sources, test.confirmations); got != test.want {
				t.Fatalf("candidateConfidence() = %.2f, want %.2f", got, test.want)
			}
		})
	}
}
