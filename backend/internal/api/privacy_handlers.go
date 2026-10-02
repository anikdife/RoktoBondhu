package api

import (
	"html/template"
	"net/http"
)

var privacyPage = template.Must(template.New("privacy").Parse(`<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>RoktoBondhu Privacy Policy</title><style>
body{font-family:system-ui,sans-serif;line-height:1.6;margin:0;background:#f4fbf1;color:#17231c}main{max-width:820px;margin:auto;padding:32px 20px 64px}h1,h2{color:#087a48}h1{margin-bottom:0}.date{color:#57645c}.card{background:white;border:1px solid #cfe4d2;border-radius:16px;padding:18px;margin:18px 0}a{color:#b51f35}li{margin:.4rem 0}</style></head><body><main>
<h1>RoktoBondhu Privacy Policy</h1><p class="date">Effective: 4 August 2026</p>
<p>RoktoBondhu is operated by {{.Operator}}. This policy explains how the RoktoBondhu Android app and API at {{.BaseURL}} handle information.</p>
<div class="card"><h2 id="deletion">Account and data deletion</h2>
<p>You can permanently delete your account in the app: open the profile menu, select <strong>Delete Account</strong>, and confirm. This removes your RoktoBondhu profile, phone number, blood group, saved location, notification token, donation counters, requests you created, uploaded requisition documents, and call-session records associated with your account.</p>
<p>If you cannot access the app, email <a href="mailto:{{.Email}}?subject=RoktoBondhu%20account%20deletion">{{.Email}}</a> with the subject <strong>RoktoBondhu account deletion</strong>. Include the phone number used for the account. We will verify control of the number before deletion and complete verified requests within 30 days.</p>
<p>Requests created by other users are retained for their service history, but the deleted donor link and completion markers associated with your profile are removed. Limited security logs may be retained temporarily where necessary for abuse prevention or legal obligations.</p></div>
<h2>Information we collect</h2><ul>
<li>Account details: name, verified phone number, blood group, availability and donation count.</li>
<li>Location: precise or approximate location used to find nearby compatible requests and donors.</li>
<li>Request details: hospital, patient or attendant information, blood group, bags needed and uploaded requisition proof.</li>
<li>Device and service data: Firebase notification token, authentication data, IP/service logs and request timestamps.</li>
<li>Call data: participant identifiers, call state and duration needed for private in-app calling. RoktoBondhu does not record call audio.</li></ul>
<h2>How information is used</h2><p>We use data to authenticate accounts, match blood requests with compatible nearby donors, deliver notifications, enable private calls, prevent abuse, maintain donation readiness and show personal/community impact reports. We do not sell personal information or use it for advertising.</p>
<h2>Service providers</h2><ul><li>Google Firebase for phone authentication and push notifications.</li><li>Twilio for private voice calling and call delivery.</li><li>Cloudflare Tunnel for secure API connectivity.</li><li>OpenStreetMap infrastructure for map tiles and location display.</li></ul>
<h2>Retention and security</h2><p>Profile and request information is retained while the account is active so the service and history features work. Uploaded documents follow their associated request and are removed when that request or account is deleted. Data is transmitted using HTTPS and stored on access-controlled infrastructure operated by {{.Operator}}. No system can guarantee absolute security.</p>
<h2>Health and emergency disclaimer</h2><p>RoktoBondhu helps people communicate about blood requests. It is not a hospital, emergency service, diagnostic tool or substitute for medical advice. Hospitals and qualified professionals make all final donor-eligibility and treatment decisions.</p>
<h2>Children</h2><p>RoktoBondhu is not intended for children under 18.</p>
<h2>Your choices</h2><p>You can deny location, notification or microphone permissions, although related features may not work. You can sign out or permanently delete your account at any time.</p>
<h2>Contact</h2><p>Privacy questions: <a href="mailto:{{.Email}}">{{.Email}}</a></p>
</main></body></html>`))

type privacyView struct{ Operator, Email, BaseURL string }

func (s *Server) handlePrivacy(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "public, max-age=3600")
	_ = privacyPage.Execute(w, privacyView{s.cfg.PrivacyOperatorName, s.cfg.PrivacyContactEmail, s.cfg.PublicBaseURL})
}

func (s *Server) handleAccountDeletionPage(w http.ResponseWriter, r *http.Request) {
	http.Redirect(w, r, "/privacy#deletion", http.StatusSeeOther)
}