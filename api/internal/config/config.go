package config

import "os"

type Config struct {
	Port                string
	GCPProjectID        string
	FirestoreDatabaseID string
	TurnstileSecretKey  string
}

func Load() *Config {
	return &Config{
		Port:                getEnv("PORT", "8080"),
		GCPProjectID:        os.Getenv("GCP_PROJECT_ID"),
		FirestoreDatabaseID: os.Getenv("FIRESTORE_DATABASE_ID"),
		TurnstileSecretKey:  os.Getenv("TURNSTILE_SECRET_KEY"),
	}
}

// Missing names the required settings that are empty.
func (c *Config) Missing() []string {
	required := map[string]string{
		"GCP_PROJECT_ID":        c.GCPProjectID,
		"FIRESTORE_DATABASE_ID": c.FirestoreDatabaseID,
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
