package api

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"

	"rokto-bondhu-backend/internal/store"
)

const adminFacilityBatchSize = 50

func (s *Server) handleAdminRedirect(w http.ResponseWriter, r *http.Request) {
	http.Redirect(w, r, r.URL.Path+"/", http.StatusTemporaryRedirect)
}

func (s *Server) handleAdminPage(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_, _ = w.Write([]byte(adminPageHTML))
}

func (s *Server) handleAdminMissingFacilityLocations(w http.ResponseWriter, r *http.Request) {
	facilities, err := s.store.ListFacilitiesMissingLocation(r.Context(), adminFacilityBatchSize)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "loading facilities without coordinates")
		return
	}
	respondJSON(w, http.StatusOK, facilities)
}

func (s *Server) handleAdminUpdateFacilityLocations(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, 512<<10)
	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()

	var payload []store.AdminFacilityLocation
	if err := decoder.Decode(&payload); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON: "+err.Error())
		return
	}
	if len(payload) == 0 || len(payload) > adminFacilityBatchSize {
		respondError(w, http.StatusBadRequest, fmt.Sprintf("JSON must contain between 1 and %d facilities", adminFacilityBatchSize))
		return
	}

	updates := make([]store.FacilityAdminUpdate, 0, len(payload))
	seen := make(map[string]struct{}, len(payload))
	for index, item := range payload {
		item.ID = strings.TrimSpace(item.ID)
		if item.ID == "" {
			respondError(w, http.StatusBadRequest, fmt.Sprintf("item %d has no id", index+1))
			return
		}
		if _, exists := seen[item.ID]; exists {
			respondError(w, http.StatusBadRequest, "duplicate facility id: "+item.ID)
			return
		}
		seen[item.ID] = struct{}{}

		if (item.Latitude == nil) != (item.Longitude == nil) {
			respondError(w, http.StatusBadRequest, "facility "+item.ID+" must have both latitude and longitude, or both null")
			return
		}
		if item.Latitude != nil {
			if *item.Latitude < -90 || *item.Latitude > 90 {
				respondError(w, http.StatusBadRequest, "latitude is outside -90 to 90 for facility "+item.ID)
				return
			}
			if *item.Longitude < -180 || *item.Longitude > 180 {
				respondError(w, http.StatusBadRequest, "longitude is outside -180 to 180 for facility "+item.ID)
				return
			}
		}
		administrativeFields := map[string]string{
			"division": item.Division,
			"district": item.District,
			"upazila":  item.Upazila,
			"thana":    item.Thana,
		}
		for field, value := range administrativeFields {
			if len(strings.TrimSpace(value)) > 200 {
				respondError(w, http.StatusBadRequest, field+" is too long for facility "+item.ID)
				return
			}
		}
		updates = append(updates, store.FacilityAdminUpdate{
			ID:        item.ID,
			Division:  strings.TrimSpace(item.Division),
			District:  strings.TrimSpace(item.District),
			Upazila:   strings.TrimSpace(item.Upazila),
			Thana:     strings.TrimSpace(item.Thana),
			Latitude:  item.Latitude,
			Longitude: item.Longitude,
		})
	}

	updated, skipped, err := s.store.UpdateMissingFacilityDetails(r.Context(), updates)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "updating missing facility details")
		return
	}
	respondJSON(w, http.StatusOK, map[string]any{
		"updated": updated,
		"skipped": skipped,
		"message": fmt.Sprintf("%d facilit%s updated; %d skipped", updated, pluralY(updated), skipped),
	})
}

func pluralY(count int64) string {
	if count == 1 {
		return "y"
	}
	return "ies"
}

const adminPageHTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>RoktoBondhu Admin</title>
<style>
:root{color-scheme:dark;--bg:#07111f;--panel:#111e30;--line:#2a3b52;--text:#edf5ff;--muted:#98a9be;--red:#ef3b4f;--green:#16c98d;--amber:#ffb84d}
*{box-sizing:border-box}body{margin:0;min-height:100vh;background:radial-gradient(circle at 85% 0,#18362e 0,transparent 36%),radial-gradient(circle at 0 15%,#351523 0,transparent 28%),var(--bg);font:15px/1.5 system-ui,sans-serif;color:var(--text)}
main{width:min(1180px,calc(100% - 28px));margin:36px auto}.brand{display:flex;align-items:center;gap:12px;margin-bottom:24px}.drop{width:42px;height:42px;border-radius:55% 55% 60% 60%;display:grid;place-items:center;background:linear-gradient(145deg,#ff5263,#bb1029);box-shadow:0 12px 30px #ef3b4f55}.brand h1{margin:0;font-size:24px}.brand span{color:var(--green)}
.panel{background:linear-gradient(145deg,#142338dd,#0d1929e8);border:1px solid #ffffff12;border-radius:24px;padding:24px;box-shadow:0 22px 70px #0008,0 1px 0 #ffffff12 inset}.eyebrow{color:var(--red);font-size:12px;font-weight:800;letter-spacing:.14em;text-transform:uppercase}.task-row{display:grid;grid-template-columns:300px 1fr;gap:18px;align-items:end;margin:12px 0 20px}label{display:block;color:var(--muted);font-size:13px;margin-bottom:7px}select,input,button,textarea{font:inherit}select,input{width:100%;height:44px;border:1px solid var(--line);border-radius:11px;background:#0a1626;color:var(--text);padding:0 12px}.summary{min-height:48px;display:flex;align-items:center;padding:0 14px;border-radius:13px;background:#ffffff08;color:var(--muted)}
.editor-head,.queue-head{display:flex;justify-content:space-between;gap:16px;align-items:center;margin:8px 0}.editor-head h2,.queue-head h2{font-size:17px;margin:0}.badge,.chip{border-radius:999px;background:#16c98d18;color:#62e3b8;padding:6px 11px;font-weight:700;font-size:12px}.chip{background:#ffffff0b;color:#c9d7e7;padding:4px 8px}.chip.source{color:#80c8ff}.chip.confidence{color:#ffd27d}
textarea{width:100%;min-height:480px;resize:vertical;border:1px solid var(--line);border-radius:16px;background:#060e19;color:#d8e8fa;padding:18px;font:13px/1.55 ui-monospace,SFMono-Regular,Consolas,monospace;outline:none}textarea:focus,input:focus,select:focus{border-color:#16c98d;outline:none;box-shadow:0 0 0 3px #16c98d22}.actions{display:flex;gap:10px;align-items:center;margin-top:16px;flex-wrap:wrap}button{border:0;border-radius:11px;padding:10px 15px;font-weight:800;cursor:pointer}.primary{background:linear-gradient(135deg,#ef3b4f,#c71539);color:#fff}.approve{background:#146d52;color:#eafff7}.secondary{background:#1c2c40;color:#d9e8fa}.danger{background:#5a2030;color:#ffdce2}.status{color:var(--muted);margin-left:auto}.status.ok{color:#62e3b8}.status.error{color:#ff7c88}.help{color:var(--muted);font-size:13px;margin-top:12px}.help code{color:#fff}.hidden{display:none!important}
.queue{display:grid;gap:16px;margin-top:16px}.empty{padding:48px;text-align:center;border:1px dashed var(--line);border-radius:16px;color:var(--muted)}.candidate{border:1px solid var(--line);border-radius:17px;padding:18px;background:#081423aa}.candidate-head{display:flex;justify-content:space-between;gap:16px;align-items:flex-start;margin-bottom:14px}.candidate-title{margin:0 0 8px;font-size:18px}.chips{display:flex;gap:7px;flex-wrap:wrap}.map{color:#80c8ff;text-decoration:none;font-weight:700;white-space:nowrap}.grid{display:grid;grid-template-columns:2fr 2fr 1fr 1fr;gap:10px}.grid .wide{grid-column:span 2}.field label{font-size:11px;margin:0 0 4px;text-transform:uppercase;letter-spacing:.06em}.source-breakdown{color:var(--muted);font-size:12px;margin-top:9px}.match-area{margin-top:14px;padding-top:14px;border-top:1px solid var(--line)}.match-row{display:grid;grid-template-columns:1fr auto;gap:8px}.results{display:grid;gap:7px;margin-top:8px}.result{display:flex;justify-content:space-between;gap:10px;align-items:center;padding:9px 11px;border:1px solid var(--line);border-radius:10px;background:#101d2e}.result small{display:block;color:var(--muted)}
@media(max-width:760px){main{margin:16px auto}.panel{padding:17px;border-radius:18px}.task-row,.grid{grid-template-columns:1fr}.grid .wide{grid-column:auto}.status{width:100%;margin:0}.candidate-head{display:block}.map{display:inline-block;margin-top:10px}textarea{min-height:400px}}
</style>
</head>
<body><main>
<div class="brand"><div class="drop">&#9829;</div><h1><b>Rokto</b><span>Bondhu</span> Admin</h1></div>
<section class="panel">
<div class="eyebrow">Server data management</div>
<div class="task-row"><div><label for="task">Choose an admin task</label><select id="task"><option value="unlisted">Unlisted facility candidates</option><option value="facility-location">Facility locations</option></select></div><div class="summary" id="summary">Review community-submitted facilities and merge verified details into the canonical directory.</div></div>

<div id="unlistedPanel">
<div class="queue-head"><h2>Pending review</h2><span class="badge" id="candidateCount">0 candidates</span></div>
<div class="actions"><button class="secondary" id="reloadCandidates">Reload queue</button><span class="status" id="candidateStatus"></span></div>
<div class="queue" id="candidateQueue"></div>
</div>

<div id="locationPanel" class="hidden">
<div class="editor-head"><h2>Editable JSON</h2><span class="badge" id="count">0 facilities</span></div>
<textarea id="editor" spellcheck="false" aria-label="Facility location JSON"></textarea>
<div class="actions"><button class="secondary" id="reload">Reload 50</button><button class="secondary" id="copy">Copy JSON</button><button class="secondary" id="paste">Paste &amp; replace</button><button class="primary" id="update">Update database</button><span class="status" id="status"></span></div>
<p class="help">Fill blank administrative fields and coordinates. Existing non-empty database values are protected.</p>
</div>
</section></main>
<script>
const task=document.querySelector('#task');
const summaries={unlisted:'Review community-submitted facilities and merge verified details into the canonical directory.','facility-location':'Loads the next 50 canonical facilities that have no saved coordinates.'};
task.addEventListener('change',()=>{const unlisted=task.value==='unlisted';document.querySelector('#unlistedPanel').classList.toggle('hidden',!unlisted);document.querySelector('#locationPanel').classList.toggle('hidden',unlisted);document.querySelector('#summary').textContent=summaries[task.value];if(unlisted)loadCandidates();else loadFacilities()});
function setStatus(el,message,type=''){el.textContent=message;el.className='status '+type}
function escapeHTML(value){return String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]))}
function sourceLabel(source){return ({osm_user_selected:'User-selected OSM coordinate',device_gps_confirmed:'Confirmed nearby GPS',manual_map_pin:'Approximate manual pin',administrative_area_approximation:'Approximate area pin',facility_database:'Verified facility coordinate'})[source]||source.replaceAll('_',' ')}
function sourceSummary(counts){return Object.entries(counts||{}).map(([key,value])=>escapeHTML(sourceLabel(key))+': '+value).join(' · ')}
function candidateCard(item){const confidence=Math.round(item.confidence*100);return '<article class="candidate" data-id="'+escapeHTML(item.id)+'">'+
'<div class="candidate-head"><div><h3 class="candidate-title">'+escapeHTML(item.display_name)+'</h3><div class="chips"><span class="chip source">'+escapeHTML(sourceLabel(item.location_source))+'</span><span class="chip">'+item.confirmation_count+' confirmation'+(item.confirmation_count===1?'':'s')+'</span><span class="chip confidence">'+confidence+'% confidence</span><span class="chip">'+item.linked_request_count+' linked request'+(item.linked_request_count===1?'':'s')+'</span></div><div class="source-breakdown">'+sourceSummary(item.source_counts)+'</div></div><a class="map" target="_blank" rel="noopener" href="https://www.openstreetmap.org/?mlat='+item.latitude+'&mlon='+item.longitude+'#map=18/'+item.latitude+'/'+item.longitude+'">Open map ↗</a></div>'+
'<div class="grid">'+field('display_name','Name',item.display_name,'wide')+field('address','Address',item.address,'wide')+field('division','Division',item.division,'')+field('district','District',item.district,'')+field('upazila','Upazila',item.upazila,'')+field('thana','Thana',item.thana,'')+field('latitude','Latitude',item.latitude,'')+field('longitude','Longitude',item.longitude,'')+'</div>'+
'<div class="actions"><button class="approve" data-action="approve">Approve as new facility</button><button class="danger" data-action="reject">Reject</button></div>'+
'<div class="match-area"><label>Match with an existing canonical facility</label><div class="match-row"><input data-role="search" value="'+escapeHTML(item.display_name)+'" placeholder="Search facility directory"><button class="secondary" data-action="search">Search</button></div><div class="results" data-role="results"></div></div></article>'}
function field(name,label,value,extra){return '<div class="field '+extra+'"><label>'+label+'</label><input data-field="'+name+'" value="'+escapeHTML(value)+'"></div>'}
function payloadFor(card,action,facilityID='',reason=''){const get=name=>card.querySelector('[data-field="'+name+'"]').value.trim();return {action,facility_id:facilityID,display_name:get('display_name'),address:get('address'),division:get('division'),district:get('district'),upazila:get('upazila'),thana:get('thana'),latitude:Number(get('latitude')),longitude:Number(get('longitude')),rejection_reason:reason}}
const candidateStatus=document.querySelector('#candidateStatus'),queue=document.querySelector('#candidateQueue'),candidateCount=document.querySelector('#candidateCount');
async function loadCandidates(){setStatus(candidateStatus,'Loading...');try{const response=await fetch('api/unlisted-facilities?status=pending_review',{cache:'no-store'});if(!response.ok)throw new Error(await response.text());const data=await response.json();candidateCount.textContent=data.length+' candidate'+(data.length===1?'':'s');queue.innerHTML=data.length?data.map(candidateCard).join(''):'<div class="empty">No unlisted facilities are waiting for review.</div>';setStatus(candidateStatus,data.length?'Ready for review':'Queue is clear','ok')}catch(error){setStatus(candidateStatus,error.message,'error')}}
async function submitReview(card,payload){setStatus(candidateStatus,'Saving review...');const response=await fetch('api/unlisted-facilities/'+encodeURIComponent(card.dataset.id)+'/review',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});const result=await response.json();if(!response.ok)throw new Error(result.error||'Review failed');card.remove();const remaining=queue.querySelectorAll('.candidate').length;candidateCount.textContent=remaining+' candidate'+(remaining===1?'':'s');if(!remaining)queue.innerHTML='<div class="empty">No unlisted facilities are waiting for review.</div>';setStatus(candidateStatus,'Review saved: '+result.status,'ok')}
queue.addEventListener('click',async event=>{const button=event.target.closest('button');if(!button)return;const card=button.closest('.candidate'),action=button.dataset.action;try{if(action==='approve'){if(confirm('Create a verified canonical facility from these corrected details?'))await submitReview(card,payloadFor(card,'approve_new'))}else if(action==='reject'){const reason=prompt('Why is this candidate being rejected?');if(reason&&reason.trim())await submitReview(card,payloadFor(card,'reject','',reason.trim()))}else if(action==='search'){const input=card.querySelector('[data-role="search"]'),results=card.querySelector('[data-role="results"]'),q=input.value.trim();if(q.length<2)throw new Error('Enter at least 2 search characters');results.innerHTML='<div class="help">Searching…</div>';const response=await fetch('api/facilities/search?q='+encodeURIComponent(q),{cache:'no-store'});if(!response.ok)throw new Error(await response.text());const data=await response.json();results.innerHTML=data.length?data.map(item=>'<div class="result"><div><b>'+escapeHTML(item.display_name)+'</b><small>'+escapeHTML([item.address,item.upazila,item.district].filter(Boolean).join(', '))+'</small></div><button class="secondary" data-action="match" data-facility-id="'+escapeHTML(item.id)+'">Match</button></div>').join(''):'<div class="help">No canonical matches found.</div>'}else if(action==='match'){if(confirm('Merge this candidate into the selected canonical facility and apply the corrected details?'))await submitReview(card,payloadFor(card,'match_existing',button.dataset.facilityId))}}catch(error){setStatus(candidateStatus,error.message,'error')}});
document.querySelector('#reloadCandidates').addEventListener('click',loadCandidates);

const editor=document.querySelector('#editor'),statusEl=document.querySelector('#status'),countEl=document.querySelector('#count');
function status(message,type=''){setStatus(statusEl,message,type)}
async function loadFacilities(){status('Loading...');try{const response=await fetch('api/facilities/missing-location',{cache:'no-store'});if(!response.ok)throw new Error(await response.text());const data=await response.json();editor.value=JSON.stringify(data,null,2);countEl.textContent=data.length+' facilit'+(data.length===1?'y':'ies');status(data.length?'Ready to edit':'No facilities are missing coordinates','ok')}catch(error){status(error.message,'error')}}
async function updateFacilities(){let data;try{data=JSON.parse(editor.value)}catch(error){status('Invalid JSON: '+error.message,'error');return}if(!Array.isArray(data)){status('The JSON root must be an array.','error');return}status('Validating and updating...');try{const response=await fetch('api/facilities/locations',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});const result=await response.json();if(!response.ok)throw new Error(result.error||'Update failed');status(result.message+'. Loading the next batch...','ok');setTimeout(loadFacilities,700)}catch(error){status(error.message,'error')}}
async function copyJSON(){try{await navigator.clipboard.writeText(editor.value);status('Whole JSON copied to clipboard','ok')}catch(error){editor.focus();editor.select();if(document.execCommand('copy'))status('Whole JSON copied to clipboard','ok');else status('Clipboard copy was blocked','error')}}
async function pasteReplace(){try{const text=await navigator.clipboard.readText();if(!text.trim()){status('Clipboard is empty','error');return}editor.value=text;const data=JSON.parse(text);countEl.textContent=Array.isArray(data)?data.length+' facilities':'Invalid JSON';status(Array.isArray(data)?'Textarea replaced':'Pasted content is not a JSON array',Array.isArray(data)?'ok':'error')}catch(error){status('Paste failed: '+error.message,'error')}}
document.querySelector('#reload').addEventListener('click',loadFacilities);document.querySelector('#copy').addEventListener('click',copyJSON);document.querySelector('#paste').addEventListener('click',pasteReplace);document.querySelector('#update').addEventListener('click',updateFacilities);loadCandidates();
</script></body></html>`
