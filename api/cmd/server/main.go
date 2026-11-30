package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"cloud.google.com/go/firestore"

	"github.com/zuno8/famiro/api/internal/config"
	"github.com/zuno8/famiro/api/internal/external/firebaseauth"
	"github.com/zuno8/famiro/api/internal/external/stripe"
	"github.com/zuno8/famiro/api/internal/external/turnstile"
	"github.com/zuno8/famiro/api/internal/handler"
	"github.com/zuno8/famiro/api/internal/license"
	"github.com/zuno8/famiro/api/internal/repository"
	"github.com/zuno8/famiro/api/internal/service"
)

func main() {
	slog.SetDefault(slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{ReplaceAttr: gcpKeys})))
	cfg := config.Load()
	if missing := cfg.Missing(); len(missing) > 0 {
		slog.Error("missing settings", "names", strings.Join(missing, ", "))
		os.Exit(1)
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	signer, err := license.NewSigner(cfg.LicenseSigningKey)
	if err != nil {
		slog.Error("bad license signing key", "error", err)
		os.Exit(1)
	}
	db, err := firestore.NewClientWithDatabase(ctx, cfg.GCPProjectID, cfg.FirestoreDatabaseID)
	if err != nil {
		slog.Error("connect firestore", "error", err)
		os.Exit(1)
	}
	defer db.Close() //nolint:errcheck // closing at exit
	auth, err := firebaseauth.New(ctx, cfg.GCPProjectID)
	if err != nil {
		slog.Error("init firebase auth", "error", err)
		os.Exit(1)
	}

	outbound := &http.Client{Timeout: 10 * time.Second}
	licenses := service.NewLicenses(stripe.New(cfg.StripeSecretKey, outbound), signer, cfg.StripePriceID, cfg.PublicURL, cfg.FreeUntil, time.Now)
	relay := service.NewRelay(repository.New(db), auth, turnstile.New(cfg.TurnstileSecretKey, outbound), time.Now)

	server := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           handler.New(auth, licenses, relay),
		ReadHeaderTimeout: 10 * time.Second,
	}
	go func() {
		<-ctx.Done()
		shutdown, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := server.Shutdown(shutdown); err != nil {
			slog.Error("shutdown", "error", err)
		}
	}()
	slog.Info("listening", "port", cfg.Port)
	if err := server.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		slog.Error("serve", "error", err)
		os.Exit(1)
	}
}

// gcpKeys names the level and message the way Cloud Logging reads them.
func gcpKeys(_ []string, a slog.Attr) slog.Attr {
	switch a.Key {
	case slog.LevelKey:
		return slog.String("severity", a.Value.String())
	case slog.MessageKey:
		return slog.String("message", a.Value.String())
	}
	return a
}
