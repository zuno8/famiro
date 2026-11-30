package model

import (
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

// ErrUpstream marks a failed call to Stripe or another service we depend on; the caller gets 502.
var ErrUpstream = errors.New("upstream")

// Error is a refusal the caller can act on, sent as {"error": Code, ...Extra} with Status.
type Error struct {
	Status int
	Code   string
	Extra  map[string]any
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
	ErrNotPaid          = Refuse(402, "not_paid")
	ErrAlreadyPaid      = Refuse(409, "already_paid")
	ErrMoved            = Refuse(409, "moved")
	ErrPassUsed         = Refuse(410, "pass_used")
	ErrTooManyPasses    = Refuse(429, "too_many_passes")
	ErrTooManyPhones    = Refuse(409, "too_many_phones")
)

func MoveLimit(next int64) *Error {
	return &Error{Status: 429, Code: "move_limit", Extra: map[string]any{"next": next}}
}

// Home is a registered hub: its owner's uid and the phones paired to it.
type Home struct {
	Hash    string
	UID     string
	Clients []string
}

type Platforms struct {
	IOS     int `json:"ios"`
	Android int `json:"android"`
	Other   int `json:"other"`
}

// Purchase is a successful, unrefunded payment for the famiro hub.
type Purchase struct {
	ID       string
	Metadata map[string]string
}

type CheckoutRequest struct {
	PriceID         string
	UID             string
	Email           string
	Locale          string
	SuccessURL      string
	CancelURL       string
	Metadata        map[string]string
	StatementSuffix string
}
