package api

import (
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"unicode/utf8"
)

func (s *Server) handleSearchFacilities(w http.ResponseWriter, r *http.Request) {
	query := strings.TrimSpace(r.URL.Query().Get("q"))
	if utf8.RuneCountInString(query) < 4 {
		respondError(w, http.StatusBadRequest, "search query must contain at least 4 characters")
		return
	}
	limit := 10
	if requested, err := strconv.Atoi(r.URL.Query().Get("limit")); err == nil && requested > 0 && requested < limit {
		limit = requested
	}
	results, err := s.store.SearchFacilities(r.Context(), query, limit)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "could not search facilities")
		return
	}
	respondJSON(w, http.StatusOK, results)
}

func (s *Server) handleSearchFacilityAreas(w http.ResponseWriter, r *http.Request) {
	query := strings.TrimSpace(r.URL.Query().Get("q"))
	if utf8.RuneCountInString(query) < 2 {
		respondError(w, http.StatusBadRequest, "area query must contain at least 2 characters")
		return
	}
	results, err := s.store.SearchFacilityAreas(r.Context(), query, 12)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "could not search facility areas")
		return
	}
	respondJSON(w, http.StatusOK, results)
}

func (s *Server) handleExternalFacilitySearch(w http.ResponseWriter, r *http.Request) {
	name := strings.TrimSpace(r.URL.Query().Get("q"))
	area := strings.TrimSpace(r.URL.Query().Get("area"))
	if utf8.RuneCountInString(name) < 4 {
		respondError(w, http.StatusBadRequest, "hospital name must contain at least 4 characters")
		return
	}
	if utf8.RuneCountInString(area) < 3 {
		respondError(w, http.StatusBadRequest, "add a district, upazila, thana or landmark")
		return
	}
	results, err := s.geocoder.Search(r.Context(), name+", "+area+", Bangladesh", 5)
	if err != nil {
		respondError(w, http.StatusBadGateway, "OpenStreetMap search is temporarily unavailable")
		return
	}
	type item struct {
		ID          string  `json:"id"`
		DisplayName string  `json:"display_name"`
		Address     string  `json:"address"`
		Latitude    float64 `json:"latitude"`
		Longitude   float64 `json:"longitude"`
	}
	out := make([]item, 0, len(results))
	for _, v := range results {
		out = append(out, item{fmt.Sprintf("osm:%s:%d", v.OSMType, v.OSMID), strings.Split(v.DisplayName, ",")[0], v.DisplayName, v.Lat, v.Lng})
	}
	respondJSON(w, http.StatusOK, out)
}
