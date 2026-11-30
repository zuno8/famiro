package service

import (
	"context"
	"fmt"
	"regexp"
	"strconv"
	"time"

	"github.com/zuno8/famiro/api/internal/license"
	"github.com/zuno8/famiro/api/internal/model"
)

const (
	moveInterval    = 30 * 24 * time.Hour
	statementSuffix = "FAMIRO"
)

// uidPattern keeps the uid safe to put in a Stripe search query.
var uidPattern = regexp.MustCompile(`^[A-Za-z0-9]{1,128}$`)

type Licenses struct {
	payments  Payments
	signer    Signer
	priceID   string
	publicURL string
	freeUntil string
	now       func() time.Time
}

func NewLicenses(payments Payments, signer Signer, priceID, publicURL, freeUntil string, now func() time.Time) *Licenses {
	return &Licenses{payments: payments, signer: signer, priceID: priceID, publicURL: publicURL, freeUntil: freeUntil, now: now}
}

func (s *Licenses) Checkout(ctx context.Context, acct model.Account, home string, platforms model.Platforms, locale string) (string, string, error) {
	if err := owner(acct); err != nil {
		return "", "", err
	}
	purchase, err := s.purchase(ctx, acct.UID, "")
	if err != nil {
		return "", "", err
	}
	if purchase != nil {
		return "", "", model.ErrAlreadyPaid
	}
	metadata := map[string]string{
		"uid":     acct.UID,
		"home":    home,
		"ios":     strconv.Itoa(platforms.IOS),
		"android": strconv.Itoa(platforms.Android),
		"other":   strconv.Itoa(platforms.Other),
	}
	return s.payments.Checkout(ctx, model.CheckoutRequest{
		PriceID:         s.priceID,
		UID:             acct.UID,
		Email:           acct.Email,
		Locale:          locale,
		SuccessURL:      s.publicURL + "/done?session={CHECKOUT_SESSION_ID}",
		CancelURL:       s.publicURL + "/cancel",
		Metadata:        metadata,
		StatementSuffix: statementSuffix,
	})
}

// License answers the hub's one license call: paid when the account bought the hub (under the move rules), else free
// until the free period ends, else not paid.
func (s *Licenses) License(ctx context.Context, acct model.Account, home, session string, move bool) (string, error) {
	if err := owner(acct); err != nil {
		return "", err
	}
	now := s.now()
	purchase, err := s.purchase(ctx, acct.UID, session)
	if err != nil {
		return "", err
	}
	if purchase != nil {
		if err := s.claimHome(ctx, purchase, home, move, now); err != nil {
			return "", err
		}
		return s.signer.Sign(home, license.Paid, "", now.UnixMilli())
	}
	if s.free(now) {
		return s.signer.Sign(home, license.Free, s.freeUntil, now.UnixMilli())
	}
	return "", model.ErrNotPaid
}

func (s *Licenses) free(now time.Time) bool {
	return s.freeUntil != "" && now.UTC().Format(time.DateOnly) <= s.freeUntil
}

func (s *Licenses) purchase(ctx context.Context, uid, session string) (*model.Purchase, error) {
	purchases, err := s.payments.Purchases(ctx, uid, session)
	if err != nil {
		return nil, fmt.Errorf("find purchase: %w", err)
	}
	if len(purchases) == 0 {
		return nil, nil
	}
	return &purchases[0], nil
}

func (s *Licenses) claimHome(ctx context.Context, purchase *model.Purchase, home string, move bool, now time.Time) error {
	current := purchase.Metadata["home"]
	if current == home {
		return nil
	}
	if current == "" {
		return s.payments.SetMetadata(ctx, purchase.ID, map[string]string{"home": home})
	}
	if !move {
		return model.ErrMoved
	}
	movedAt, _ := strconv.ParseInt(purchase.Metadata["moved_at"], 10, 64)
	next := time.UnixMilli(movedAt).Add(moveInterval)
	if movedAt != 0 && now.Before(next) {
		return model.MoveLimit(next.UnixMilli())
	}
	return s.payments.SetMetadata(ctx, purchase.ID, map[string]string{"home": home, "moved_at": strconv.FormatInt(now.UnixMilli(), 10)})
}

func owner(acct model.Account) error {
	if acct.Client != "" || !uidPattern.MatchString(acct.UID) {
		return model.ErrUnauthorized
	}
	if !acct.Verified || acct.Email == "" {
		return model.ErrEmailNotVerified
	}
	return nil
}
