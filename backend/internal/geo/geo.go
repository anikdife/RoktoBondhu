package geo

import (
    "context"
    "encoding/json"
    "fmt"
    "net/http"
    "net/url"
    "strconv"
    "strings"
    "sync"
    "time"
)

const nominatimURL = "https://nominatim.openstreetmap.org/search"

type SearchResult struct {
    DisplayName string  `json:"display_name"`
    Lat float64 `json:"latitude"`
    Lng float64 `json:"longitude"`
    OSMType string `json:"osm_type"`
    OSMID int64 `json:"osm_id"`
}
type cachedSearch struct { results []SearchResult; expires time.Time }
type Geocoder struct {
    httpClient *http.Client
    userAgent string
    mu sync.Mutex
    lastCall time.Time
    cache map[string]cachedSearch
}
func NewGeocoder() *Geocoder { return &Geocoder{httpClient:&http.Client{Timeout:10*time.Second}, userAgent:"RoktoBondhu/1.0 (blood donation app, Bangladesh)", cache:make(map[string]cachedSearch)} }

// Search is intentionally explicit (never keystroke autocomplete), serialized
// to one public-Nominatim call per second, Bangladesh-only, and cached for a day.
func (g *Geocoder) Search(ctx context.Context, query string, limit int) ([]SearchResult, error) {
    query = strings.TrimSpace(query); if query == "" { return nil, fmt.Errorf("query is required") }
    if limit < 1 || limit > 10 { limit = 5 }; key := strings.ToLower(query)
    g.mu.Lock()
    if c, ok := g.cache[key]; ok && time.Now().Before(c.expires) { out:=append([]SearchResult(nil),c.results...); g.mu.Unlock(); return out,nil }
    wait := time.Until(g.lastCall.Add(time.Second))
    if wait > 0 { g.mu.Unlock(); timer:=time.NewTimer(wait); select { case <-ctx.Done(): timer.Stop(); return nil,ctx.Err(); case <-timer.C: }; g.mu.Lock() }
    g.lastCall=time.Now(); g.mu.Unlock()
    params:=url.Values{"q":{query},"format":{"jsonv2"},"limit":{strconv.Itoa(limit)},"countrycodes":{"bd"},"addressdetails":{"1"}}
    req,err:=http.NewRequestWithContext(ctx,http.MethodGet,nominatimURL+"?"+params.Encode(),nil); if err!=nil{return nil,err}; req.Header.Set("User-Agent",g.userAgent)
    resp,err:=g.httpClient.Do(req); if err!=nil{return nil,fmt.Errorf("calling nominatim: %w",err)}; defer resp.Body.Close()
    if resp.StatusCode!=http.StatusOK{return nil,fmt.Errorf("nominatim returned status %d",resp.StatusCode)}
    var raw []struct{ DisplayName string `json:"display_name"`; Lat string `json:"lat"`; Lon string `json:"lon"`; OSMType string `json:"osm_type"`; OSMID int64 `json:"osm_id"` }
    if err:=json.NewDecoder(resp.Body).Decode(&raw);err!=nil{return nil,fmt.Errorf("decoding nominatim response: %w",err)}
    results:=make([]SearchResult,0,len(raw)); for _,item:=range raw { lat,e1:=strconv.ParseFloat(item.Lat,64); lng,e2:=strconv.ParseFloat(item.Lon,64); if e1==nil&&e2==nil { results=append(results,SearchResult{item.DisplayName,lat,lng,item.OSMType,item.OSMID}) } }
    g.mu.Lock(); g.cache[key]=cachedSearch{append([]SearchResult(nil),results...),time.Now().Add(24*time.Hour)}; g.mu.Unlock(); return results,nil
}
func (g *Geocoder) Geocode(ctx context.Context, query string) (float64,float64,error) { results,err:=g.Search(ctx,query,1); if err!=nil{return 0,0,err}; if len(results)==0{return 0,0,fmt.Errorf("no location found for %q",query)}; return results[0].Lat,results[0].Lng,nil }
