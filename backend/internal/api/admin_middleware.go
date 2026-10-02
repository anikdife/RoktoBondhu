package api

import (
    "net"
    "net/http"
    "strings"
)

var tailscaleRange = func() *net.IPNet {
    _, network, _ := net.ParseCIDR("100.64.0.0/10")
    return network
}()

func (s *Server) requireTailscaleAdmin(next http.Handler) http.Handler {
    return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
        remoteHost, _, err := net.SplitHostPort(r.RemoteAddr)
        if err != nil {
            remoteHost = r.RemoteAddr
        }
        remoteIP := net.ParseIP(strings.TrimSpace(remoteHost))

        requestHost := r.Host
        if host, _, err := net.SplitHostPort(r.Host); err == nil {
            requestHost = host
        }
        requestHost = strings.Trim(strings.TrimSpace(requestHost), "[]")

        sourceIsTailscale := remoteIP != nil && tailscaleRange.Contains(remoteIP)
        sourceIsLoopback := remoteIP != nil && remoteIP.IsLoopback()
        // Docker may SNAT direct traffic arriving through the Tailscale-only
        // published port. The original destination Host remains the Tailscale IP.
        dockerToTailscaleHost := remoteIP != nil && remoteIP.IsPrivate() &&
            strings.EqualFold(requestHost, s.cfg.AdminTailscaleHost)
        // Tailscale Serve terminates HTTPS and forwards locally. Serve removes
        // spoofed identity headers and adds this header only for tailnet traffic.
        // Also require private proxy traffic and the exact configured Serve DNS.
        serveIdentity := strings.TrimSpace(r.Header.Get("Tailscale-User-Login"))
        fromTailscaleServe := serveIdentity != "" && remoteIP != nil &&
            (remoteIP.IsLoopback() || remoteIP.IsPrivate()) &&
            strings.EqualFold(requestHost, s.cfg.AdminTailscaleServeHost)

        if !sourceIsTailscale && !sourceIsLoopback && !dockerToTailscaleHost && !fromTailscaleServe {
            http.Error(w, "admin console is available only through Tailscale", http.StatusForbidden)
            return
        }
        if s.cfg.AdminPassword == "" {
            http.Error(w, "admin console is disabled: ADMIN_PASSWORD is not configured", http.StatusServiceUnavailable)
            return
        }
        username, password, ok := r.BasicAuth()
        if !ok || username != "admin" || password != s.cfg.AdminPassword {
            w.Header().Set("WWW-Authenticate", `Basic realm="RoktoBondhu Admin", charset="UTF-8"`)
            http.Error(w, "admin authentication required", http.StatusUnauthorized)
            return
        }
        w.Header().Set("Cache-Control", "no-store")
        w.Header().Set("X-Frame-Options", "DENY")
        w.Header().Set("X-Content-Type-Options", "nosniff")
        next.ServeHTTP(w, r)
    })
}