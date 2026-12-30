package model

import (
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"fmt"
)

// Account is the signed-in caller. Home and Clients come from an owner's custom claims after it registered a hub;
// Client is set only on a phone's token.
type Account struct {
	UID      string
	Email    string
	Verified bool
	Home     string
	Clients  []string
	Client   string
}

// ErrUpstream marks a failed call to a service we depend on; the caller gets 502.
var ErrUpstream = errors.New("upstream")

// Error is a refusal the caller can act on, sent as {"error": Code} with Status.
type Error struct {
	Status int
	Code   string
}

func (e *Error) Error() string { return fmt.Sprintf("%d %s", e.Status, e.Code) }

func Refuse(status int, code string) *Error { return &Error{Status: status, Code: code} }

var (
	ErrBadRequest       = Refuse(400, "bad_request")
	ErrUnauthorized     = Refuse(401, "unauthorized")
	ErrEmailNotVerified = Refuse(403, "email_not_verified")
	ErrNoHub            = Refuse(403, "no_hub")
	ErrBot              = Refuse(403, "bot_check")
	ErrNotFound         = Refuse(404, "not_found")
	ErrPassUsed         = Refuse(410, "pass_used")
	ErrTooManyPasses    = Refuse(429, "too_many_passes")
	ErrTooManyPhones    = Refuse(409, "too_many_phones")
)

// Home is a registered hub: its owner's uid and the phones paired to it.
type Home struct {
	Hash    string
	UID     string
	Clients []string
}

// HomeHash is base64url(SHA-256(homeId)), the hub's identity on the server.
func HomeHash(homeID string) string {
	sum := sha256.Sum256([]byte(homeID))
	return base64.RawURLEncoding.EncodeToString(sum[:])
}
