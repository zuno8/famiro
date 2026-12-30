package service

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"regexp"
	"time"

	"github.com/zuno8/famiro/api/internal/model"
)

const (
	passTTL       = 5 * time.Minute
	passesPerDay  = 10
	offerTTL      = 5 * time.Minute
	pairingTTL    = 10 * time.Minute
	phonesPerHome = 30
	offerMax      = 1024
)

var (
	homeIDPattern = regexp.MustCompile(`^[A-Za-z0-9_-]{22}$`)
	codeIDPattern = regexp.MustCompile(`^[A-Za-z0-9_-]{22}$`)
	platforms     = map[string]bool{"ios": true, "android": true, "other": true}
)

// Relay decides who may use the Firestore relay. It issues every relay sign-in: the owner's account gets
// {home, clients} when it registers a hub, and a phone gets a custom token {home, client} for a one-time pass from
// that hub. The rules then let each sign-in reach only its own slots.
type Relay struct {
	store Store
	auth  Auth
	bots  BotCheck
	now   func() time.Time
}

func NewRelay(store Store, auth Auth, bots BotCheck, now func() time.Time) *Relay {
	return &Relay{store: store, auth: auth, bots: bots, now: now}
}

func (s *Relay) RegisterHub(ctx context.Context, acct model.Account, home, turnstile, remoteIP string) error {
	if err := owner(acct); err != nil {
		return err
	}
	if err := s.human(ctx, turnstile, remoteIP); err != nil {
		return err
	}
	existing, err := s.store.Home(ctx, home)
	if err != nil {
		return err
	}
	clients := []string{}
	if existing != nil {
		clients = existing.Clients
		if existing.UID != acct.UID {
			if err := s.auth.SetClaims(ctx, existing.UID, nil); err != nil {
				return err
			}
		}
	}
	if err := s.store.SaveHome(ctx, model.Home{Hash: home, UID: acct.UID, Clients: clients}); err != nil {
		return err
	}
	return s.auth.SetClaims(ctx, acct.UID, ownerClaims(home, clients))
}

// Grant gives the hub a one-time pass for its pairing QR or code.
func (s *Relay) Grant(ctx context.Context, acct model.Account) (string, error) {
	if _, err := s.hubOwner(ctx, acct); err != nil {
		return "", err
	}
	pass, err := randomID()
	if err != nil {
		return "", err
	}
	now := s.now()
	if err := s.store.Grant(ctx, acct.Home, digest(pass), day(now), now.Add(passTTL), passesPerDay); err != nil {
		return "", err
	}
	return pass, nil
}

type PairRequest struct {
	Pass     string
	HomeID   string
	Request  string
	Platform string
}

// Pair burns the pass, puts the phone's pairing request in the hub's pairing slot, adds the phone to the hub's
// sign-in and returns the phone's own sign-in token.
func (s *Relay) Pair(ctx context.Context, r PairRequest) (string, error) {
	if !homeIDPattern.MatchString(r.HomeID) || !platforms[r.Platform] || r.Pass == "" {
		return "", model.ErrBadRequest
	}
	client, err := clientID(r.Request)
	if err != nil {
		return "", model.ErrBadRequest
	}
	hash := model.HomeHash(r.HomeID)
	now := s.now()
	home, err := s.store.Redeem(ctx, digest(r.Pass), now)
	if err != nil {
		return "", err
	}
	if home != hash {
		return "", model.ErrPassUsed
	}
	updated, err := s.store.AddClient(ctx, hash, client, phonesPerHome)
	if err != nil {
		return "", err
	}
	if err := s.auth.SetClaims(ctx, updated.UID, ownerClaims(hash, updated.Clients)); err != nil {
		return "", err
	}
	if err := s.store.PutPairing(ctx, r.HomeID, r.Request, now.Add(pairingTTL)); err != nil {
		return "", err
	}
	if err := s.store.AddStat(ctx, hash, r.Platform, day(now)); err != nil {
		return "", err
	}
	return s.auth.CustomToken(ctx, client, map[string]any{"home": hash, "client": client})
}

func (s *Relay) PublishOffer(ctx context.Context, acct model.Account, id, sealed string) error {
	if !codeIDPattern.MatchString(id) || sealed == "" || len(sealed) > offerMax {
		return model.ErrBadRequest
	}
	if _, err := s.hubOwner(ctx, acct); err != nil {
		return err
	}
	return s.store.PutOffer(ctx, id, sealed, acct.Home, s.now().Add(offerTTL))
}

func (s *Relay) Offer(ctx context.Context, id, turnstile, remoteIP string) (string, error) {
	if !codeIDPattern.MatchString(id) {
		return "", model.ErrBadRequest
	}
	if err := s.human(ctx, turnstile, remoteIP); err != nil {
		return "", err
	}
	return s.store.Offer(ctx, id, s.now())
}

// Revoke removes a phone: off the hub's sign-in, its own sign-ins cancelled, its slots deleted.
func (s *Relay) Revoke(ctx context.Context, acct model.Account, homeID, client string) error {
	if !homeIDPattern.MatchString(homeID) || client == "" {
		return model.ErrBadRequest
	}
	if _, err := s.hubOwner(ctx, acct); err != nil {
		return err
	}
	if model.HomeHash(homeID) != acct.Home {
		return model.ErrNoHub
	}
	updated, err := s.store.RemoveClient(ctx, acct.Home, client)
	if err != nil {
		return err
	}
	if err := s.auth.SetClaims(ctx, updated.UID, ownerClaims(acct.Home, updated.Clients)); err != nil {
		return err
	}
	if err := s.auth.SignOut(ctx, client); err != nil {
		return err
	}
	return s.store.DeleteSlots(ctx, homeID, client)
}

func (s *Relay) hubOwner(ctx context.Context, acct model.Account) (*model.Home, error) {
	if err := owner(acct); err != nil {
		return nil, err
	}
	if acct.Home == "" {
		return nil, model.ErrNoHub
	}
	home, err := s.store.Home(ctx, acct.Home)
	if err != nil {
		return nil, err
	}
	if home == nil || home.UID != acct.UID {
		return nil, model.ErrNoHub
	}
	return home, nil
}

func owner(acct model.Account) error {
	if acct.Client != "" {
		return model.ErrUnauthorized
	}
	if !acct.Verified || acct.Email == "" {
		return model.ErrEmailNotVerified
	}
	return nil
}

func (s *Relay) human(ctx context.Context, token, remoteIP string) error {
	ok, err := s.bots.Verify(ctx, token, remoteIP)
	if err != nil {
		return fmt.Errorf("bot check: %w", err)
	}
	if !ok {
		return model.ErrBot
	}
	return nil
}

func ownerClaims(home string, clients []string) map[string]any {
	return map[string]any{"home": home, "clients": clients}
}

func clientID(request string) (string, error) {
	var r struct {
		Pub string `json:"pub"`
	}
	if err := json.Unmarshal([]byte(request), &r); err != nil {
		return "", fmt.Errorf("decode pairing request: %w", err)
	}
	pub, err := base64.RawURLEncoding.DecodeString(r.Pub)
	if err != nil || len(pub) != 32 {
		return "", fmt.Errorf("pairing request key")
	}
	sum := sha256.Sum256(pub)
	return base64.RawURLEncoding.EncodeToString(sum[:16]), nil
}

func randomID() (string, error) {
	b := make([]byte, 16)
	if _, err := rand.Read(b); err != nil {
		return "", fmt.Errorf("random pass: %w", err)
	}
	return base64.RawURLEncoding.EncodeToString(b), nil
}

func digest(secret string) string {
	sum := sha256.Sum256([]byte(secret))
	return base64.RawURLEncoding.EncodeToString(sum[:])
}

func day(t time.Time) string { return t.UTC().Format(time.DateOnly) }
