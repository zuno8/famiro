// Package repository keeps famiro-api's records in Firestore, in the same database as the relay mailbox.
package repository

import (
	"context"
	"errors"
	"fmt"
	"slices"
	"time"

	"cloud.google.com/go/firestore"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"

	"github.com/zuno8/famiro/api/internal/model"
)

const (
	homes   = "homes"
	passes  = "passes"
	grants  = "grants"
	offers  = "offers"
	mailbox = "mailbox"
	stats   = "stats"
)

type Repository struct {
	db *firestore.Client
}

func New(db *firestore.Client) *Repository { return &Repository{db: db} }

type homeDoc struct {
	UID     string   `firestore:"uid"`
	Clients []string `firestore:"clients"`
}

type passDoc struct {
	Home     string    `firestore:"home"`
	ExpireAt time.Time `firestore:"expireAt"`
}

type grantDoc struct {
	N int `firestore:"n"`
}

type offerDoc struct {
	Sealed   string    `firestore:"sealed"`
	Home     string    `firestore:"home"`
	ExpireAt time.Time `firestore:"expireAt"`
}

func (r *Repository) Home(ctx context.Context, hash string) (*model.Home, error) {
	snap, err := r.db.Collection(homes).Doc(hash).Get(ctx)
	if notFound(err) {
		return nil, nil
	}
	if err != nil {
		return nil, fmt.Errorf("get home: %w", err)
	}
	return toHome(hash, snap)
}

func (r *Repository) SaveHome(ctx context.Context, home model.Home) error {
	if _, err := r.db.Collection(homes).Doc(home.Hash).Set(ctx, homeDoc{UID: home.UID, Clients: home.Clients}); err != nil {
		return fmt.Errorf("save home: %w", err)
	}
	return nil
}

func (r *Repository) AddClient(ctx context.Context, hash, client string, max int) (*model.Home, error) {
	return r.updateClients(ctx, hash, func(clients []string) ([]string, error) {
		if slices.Contains(clients, client) {
			return clients, nil
		}
		if len(clients) >= max {
			return nil, model.ErrTooManyPhones
		}
		return append(clients, client), nil
	})
}

func (r *Repository) RemoveClient(ctx context.Context, hash, client string) (*model.Home, error) {
	return r.updateClients(ctx, hash, func(clients []string) ([]string, error) {
		return slices.DeleteFunc(clients, func(c string) bool { return c == client }), nil
	})
}

func (r *Repository) updateClients(ctx context.Context, hash string, change func([]string) ([]string, error)) (*model.Home, error) {
	ref := r.db.Collection(homes).Doc(hash)
	var home *model.Home
	err := r.db.RunTransaction(ctx, func(ctx context.Context, tx *firestore.Transaction) error {
		snap, err := tx.Get(ref)
		if notFound(err) {
			return model.ErrNoHub
		}
		if err != nil {
			return fmt.Errorf("get home: %w", err)
		}
		current, err := toHome(hash, snap)
		if err != nil {
			return err
		}
		clients, err := change(slices.Clone(current.Clients))
		if err != nil {
			return err
		}
		current.Clients = clients
		home = current
		return tx.Set(ref, homeDoc{UID: current.UID, Clients: clients})
	})
	if err != nil {
		return nil, wrap("update phones", err)
	}
	return home, nil
}

func (r *Repository) Grant(ctx context.Context, home, passHash, day string, expires time.Time, max int) error {
	counter := r.db.Collection(grants).Doc(home + "_" + day)
	pass := r.db.Collection(passes).Doc(passHash)
	err := r.db.RunTransaction(ctx, func(ctx context.Context, tx *firestore.Transaction) error {
		var count grantDoc
		snap, err := tx.Get(counter)
		switch {
		case notFound(err):
		case err != nil:
			return fmt.Errorf("get grants: %w", err)
		default:
			if err := snap.DataTo(&count); err != nil {
				return fmt.Errorf("decode grants: %w", err)
			}
		}
		if count.N >= max {
			return model.ErrTooManyPasses
		}
		if err := tx.Set(counter, grantDoc{N: count.N + 1}); err != nil {
			return err
		}
		return tx.Create(pass, passDoc{Home: home, ExpireAt: expires})
	})
	return wrap("grant pass", err)
}

// Redeem burns a pass: it works once, before it expires.
func (r *Repository) Redeem(ctx context.Context, passHash string, now time.Time) (string, error) {
	ref := r.db.Collection(passes).Doc(passHash)
	var home string
	err := r.db.RunTransaction(ctx, func(ctx context.Context, tx *firestore.Transaction) error {
		snap, err := tx.Get(ref)
		if notFound(err) {
			return model.ErrPassUsed
		}
		if err != nil {
			return fmt.Errorf("get pass: %w", err)
		}
		var pass passDoc
		if err := snap.DataTo(&pass); err != nil {
			return fmt.Errorf("decode pass: %w", err)
		}
		if now.After(pass.ExpireAt) {
			return model.ErrPassUsed
		}
		home = pass.Home
		return tx.Delete(ref)
	})
	if err != nil {
		return "", wrap("redeem pass", err)
	}
	return home, nil
}

func (r *Repository) PutOffer(ctx context.Context, id, sealed, home string, expires time.Time) error {
	if _, err := r.db.Collection(offers).Doc(id).Set(ctx, offerDoc{Sealed: sealed, Home: home, ExpireAt: expires}); err != nil {
		return fmt.Errorf("put offer: %w", err)
	}
	return nil
}

func (r *Repository) Offer(ctx context.Context, id string, now time.Time) (string, error) {
	snap, err := r.db.Collection(offers).Doc(id).Get(ctx)
	if notFound(err) {
		return "", model.ErrNotFound
	}
	if err != nil {
		return "", fmt.Errorf("get offer: %w", err)
	}
	var offer offerDoc
	if err := snap.DataTo(&offer); err != nil {
		return "", fmt.Errorf("decode offer: %w", err)
	}
	if now.After(offer.ExpireAt) {
		return "", model.ErrNotFound
	}
	return offer.Sealed, nil
}

func (r *Repository) PutPairing(ctx context.Context, homeID, request string, expires time.Time) error {
	doc := map[string]any{"env": request, "expireAt": expires}
	if _, err := r.db.Collection(mailbox).Doc(homeID+"_p").Set(ctx, doc); err != nil {
		return fmt.Errorf("put pairing request: %w", err)
	}
	return nil
}

func (r *Repository) DeleteSlots(ctx context.Context, homeID, client string) error {
	for _, id := range []string{homeID + "_c_" + client, homeID + "_r_" + client} {
		if _, err := r.db.Collection(mailbox).Doc(id).Delete(ctx); err != nil {
			return fmt.Errorf("delete slot: %w", err)
		}
	}
	return nil
}

func (r *Repository) AddStat(ctx context.Context, home, platform, day string) error {
	doc := map[string]any{"home": home, "platform": platform, "day": day}
	if _, _, err := r.db.Collection(stats).Add(ctx, doc); err != nil {
		return fmt.Errorf("add stat: %w", err)
	}
	return nil
}

func toHome(hash string, snap *firestore.DocumentSnapshot) (*model.Home, error) {
	var doc homeDoc
	if err := snap.DataTo(&doc); err != nil {
		return nil, fmt.Errorf("decode home: %w", err)
	}
	return &model.Home{Hash: hash, UID: doc.UID, Clients: doc.Clients}, nil
}

func notFound(err error) bool { return status.Code(err) == codes.NotFound }

// wrap keeps a refusal as it is, so the handler can answer it, and wraps any other failure.
func wrap(action string, err error) error {
	if err == nil {
		return nil
	}
	var refusal *model.Error
	if errors.As(err, &refusal) {
		return refusal
	}
	return fmt.Errorf("%s: %w", action, err)
}
