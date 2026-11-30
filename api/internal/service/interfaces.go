package service

import (
	"context"
	"time"

	"github.com/zuno8/famiro/api/internal/license"
	"github.com/zuno8/famiro/api/internal/model"
)

type Payments interface {
	Purchases(ctx context.Context, uid, session string) ([]model.Purchase, error)
	SetMetadata(ctx context.Context, id string, metadata map[string]string) error
	Checkout(ctx context.Context, r model.CheckoutRequest) (url, session string, err error)
}

type Signer interface {
	Sign(home string, state license.State, until string, issued int64) (string, error)
}

// Store holds what famiro-api keeps: registered hubs and their phones, one-time pairing passes, typed-code offers,
// the pairing slot it writes for a phone, and the pairing stats.
type Store interface {
	Home(ctx context.Context, hash string) (*model.Home, error)
	SaveHome(ctx context.Context, home model.Home) error
	AddClient(ctx context.Context, hash, client string, max int) (*model.Home, error)
	RemoveClient(ctx context.Context, hash, client string) (*model.Home, error)
	Grant(ctx context.Context, home, passHash, day string, expires time.Time, max int) error
	Redeem(ctx context.Context, passHash string, now time.Time) (home string, err error)
	PutOffer(ctx context.Context, id, sealed, home string, expires time.Time) error
	Offer(ctx context.Context, id string, now time.Time) (string, error)
	PutPairing(ctx context.Context, homeID, request string, expires time.Time) error
	DeleteSlots(ctx context.Context, homeID, client string) error
	AddStat(ctx context.Context, home, platform, day string) error
}

type Auth interface {
	SetClaims(ctx context.Context, uid string, claims map[string]any) error
	CustomToken(ctx context.Context, uid string, claims map[string]any) (string, error)
	SignOut(ctx context.Context, uid string) error
}

type BotCheck interface {
	Verify(ctx context.Context, token, remoteIP string) (bool, error)
}
