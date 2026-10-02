// Command api is the Rokto-Bondhu backend entrypoint. It wires config,
// database, push, calling, geocoding and auth together and serves HTTP.
package main

import (
	"context"
	"errors"
	"log"
	"net/http"
	"os/signal"
	"syscall"
	"time"

	"rokto-bondhu-backend/internal/api"
	"rokto-bondhu-backend/internal/auth"
	"rokto-bondhu-backend/internal/calling"
	"rokto-bondhu-backend/internal/config"
	"rokto-bondhu-backend/internal/db"
	"rokto-bondhu-backend/internal/geo"
	"rokto-bondhu-backend/internal/notify"
	"rokto-bondhu-backend/internal/store"
)

func main() {
	if err := run(); err != nil {
		log.Fatal(err)
	}
}

func run() error {
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	cfg, err := config.Load()
	if err != nil {
		return err
	}

	pool, err := db.Connect(ctx, cfg.DatabaseURL)
	if err != nil {
		return err
	}
	defer pool.Close()
	log.Println("connected to database")

	fcmClient, err := notify.NewFCMClient(cfg.GoogleServiceAccountFile)
	if err != nil {
		return err
	}

	twilioClient := calling.NewTwilioClient(cfg.TwilioAccountSID, cfg.TwilioAuthToken, cfg.TwilioProxyServiceSID)
	voiceClient := calling.NewVoiceClient(cfg.TwilioAccountSID, cfg.TwilioAuthToken, cfg.TwilioAPIKeySID, cfg.TwilioAPIKeySecret, cfg.TwilioTwiMLAppSID, cfg.TwilioPushCredentialSID, cfg.TwilioVoiceWebhookURL)
	geocoder := geo.NewGeocoder()
	verifier := auth.NewFirebaseVerifier(cfg.FirebaseProjectID)
	st := store.New(pool)

	// Expiry is enforced in SQL as well as by this worker, so stale requests
	// cannot be accepted even between timer ticks.
	expireNow := func() {
		expiry, err := st.ExpireStaleRequests(ctx)
		if err != nil {
			log.Printf("expiring stale requests: %v", err)
			return
		}
		for _, sid := range expiry.SessionSIDs {
			if err := twilioClient.CloseSession(ctx, sid); err != nil {
				log.Printf("closing expired proxy session %s: %v", sid, err)
			}
		}
		if len(expiry.FCMTokens) > 0 {
			fcmClient.SendToTokens(ctx, expiry.FCMTokens, "Blood request expired", "The request activity window has ended.", map[string]string{"type": "request_expired"})
		}
	}
	expireNow()
	go func() {
		ticker := time.NewTicker(time.Minute)
		defer ticker.Stop()
		for {
			select {
			case <-ticker.C:
				expireNow()
			case <-ctx.Done():
				return
			}
		}
	}()

	server := api.NewServer(cfg, st, fcmClient, twilioClient, voiceClient, geocoder, verifier)

	httpServer := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           server.Routes(),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second,
		WriteTimeout:      15 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	errCh := make(chan error, 1)
	go func() {
		log.Printf("rokto-bondhu api listening on :%s", cfg.Port)
		if err := httpServer.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			errCh <- err
		}
	}()

	select {
	case err := <-errCh:
		return err
	case <-ctx.Done():
		log.Println("shutting down...")
	}

	shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return httpServer.Shutdown(shutdownCtx)
}
