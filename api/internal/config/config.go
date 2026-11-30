package config

import (
	"os"
	"strings"
)

type Config struct {
	Port                string
	GCPProjectID        string
	FirestoreDatabaseID string
	PublicURL           string
	StripeSecretKey     string
	StripePriceID       string
	LicenseSigningKey   string
	TurnstileSecretKey  string
	FreeUntil           string
}

func Load() *Config {
	return &Config{
		Port:                getEnv("PORT", "8080"),
		GCPProjectID:        os.Getenv("GCP_PROJECT_ID"),
		FirestoreDatabaseID: os.Getenv("FIRESTORE_DATABASE_ID"),
		PublicURL:           strings.TrimRight(os.Getenv("PUBLIC_URL"), "/"),
		StripeSecretKey:     os.Getenv("STRIPE_SECRET_KEY"),
		StripePriceID:       os.Getenv("STRIPE_PRICE_ID"),
		LicenseSigningKey:   os.Getenv("LICENSE_SIGNING_KEY"),
		TurnstileSecretKey:  os.Getenv("TURNSTILE_SECRET_KEY"),
		FreeUntil:           os.Getenv("FREE_UNTIL"),
	}
}

// Missing names the required settings that are empty.
func (c *Config) Missing() []string {
	required := map[string]string{
		"GCP_PROJECT_ID":        c.GCPProjectID,
		"FIRESTORE_DATABASE_ID": c.FirestoreDatabaseID,
		"PUBLIC_URL":            c.PublicURL,
		"STRIPE_SECRET_KEY":     c.StripeSecretKey,
		"STRIPE_PRICE_ID":       c.StripePriceID,
		"LICENSE_SIGNING_KEY":   c.LicenseSigningKey,
		"TURNSTILE_SECRET_KEY":  c.TurnstileSecretKey,
	}
	var missing []string
	for name, value := range required {
		if value == "" {
			missing = append(missing, name)
		}
	}
	return missing
}

func getEnv(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}
