// Package license signs the licenses the hub verifies. The payload bytes must match famiro/core License exactly.
package license

import (
	"crypto/ed25519"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"fmt"
)

const Product = "famiro"

type State string

const (
	Paid State = "paid"
	Free State = "free"
)

type claims struct {
	Home    string `json:"home"`
	Product string `json:"product"`
	State   State  `json:"state"`
	Until   string `json:"until,omitempty"`
	Issued  int64  `json:"issued"`
}

type Signer struct {
	key ed25519.PrivateKey
}

func NewSigner(seed string) (*Signer, error) {
	raw, err := base64.RawURLEncoding.DecodeString(seed)
	if err != nil {
		return nil, fmt.Errorf("decode signing seed: %w", err)
	}
	if len(raw) != ed25519.SeedSize {
		return nil, fmt.Errorf("signing seed is %d bytes, want %d", len(raw), ed25519.SeedSize)
	}
	return &Signer{key: ed25519.NewKeyFromSeed(raw)}, nil
}

func (s *Signer) Sign(home string, state State, until string, issued int64) (string, error) {
	payload, err := json.Marshal(claims{Home: home, Product: Product, State: state, Until: until, Issued: issued})
	if err != nil {
		return "", fmt.Errorf("encode license: %w", err)
	}
	signature := ed25519.Sign(s.key, payload)
	return b64(payload) + "." + b64(signature), nil
}

// HomeHash is base64url(SHA-256(homeId)), the hub's identity on the server.
func HomeHash(homeID string) string {
	sum := sha256.Sum256([]byte(homeID))
	return b64(sum[:])
}

func b64(b []byte) string { return base64.RawURLEncoding.EncodeToString(b) }
