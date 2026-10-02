package store

import "testing"

func TestTrustLabel(t *testing.T) {
	tests := []struct {
		ratings  int
		positive int
		want     string
	}{
		{ratings: 0, positive: 0, want: "Limited feedback"},
		{ratings: 2, positive: 2, want: "Limited feedback"},
		{ratings: 5, positive: 4, want: "Highly trusted"},
		{ratings: 5, positive: 3, want: "Trusted"},
		{ratings: 5, positive: 2, want: "Building trust"},
	}
	for _, test := range tests {
		if got := trustLabel(test.ratings, test.positive); got != test.want {
			t.Fatalf("trustLabel(%d, %d) = %q, want %q", test.ratings, test.positive, got, test.want)
		}
	}
}
