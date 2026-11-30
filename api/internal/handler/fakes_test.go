package handler

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/zuno8/famiro/api/internal/license"
	"github.com/zuno8/famiro/api/internal/model"
	"github.com/zuno8/famiro/api/internal/service"
)

const (
	uid       = "user1"
	email     = "user1@example.com"
	ownerTok  = "owner"
	home      = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
	otherHome = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"
)

var now = time.UnixMilli(1763870000000).UTC()

type fakeVerifier map[string]model.Account

func (f fakeVerifier) Verify(_ context.Context, token string) (model.Account, error) {
	acct, ok := f[token]
	if !ok {
		return model.Account{}, errors.New("bad token")
	}
	return acct, nil
}

type intent struct {
	id       string
	uid      string
	metadata map[string]string
	refunded bool
}

type fakePayments struct {
	intents   []*intent
	sessions  map[string]*intent
	checkouts []model.CheckoutRequest
	updates   []map[string]string
	searches  int
	failing   bool
}

func (f *fakePayments) paid(metadata map[string]string, refunded bool) *intent {
	i := &intent{id: "pi_" + string(rune('1'+len(f.intents))), uid: uid, metadata: metadata, refunded: refunded}
	f.intents = append(f.intents, i)
	return i
}

func (f *fakePayments) Purchases(_ context.Context, uid, session string) ([]model.Purchase, error) {
	if f.failing {
		return nil, model.ErrUpstream
	}
	var found []*intent
	if session != "" {
		if i := f.sessions[session]; i != nil {
			found = append(found, i)
		}
	} else {
		f.searches++
		for _, i := range f.intents {
			if i.uid == uid {
				found = append(found, i)
			}
		}
	}
	var out []model.Purchase
	for _, i := range found {
		if !i.refunded {
			out = append(out, model.Purchase{ID: i.id, Metadata: i.metadata})
		}
	}
	return out, nil
}

func (f *fakePayments) SetMetadata(_ context.Context, id string, metadata map[string]string) error {
	f.updates = append(f.updates, metadata)
	for _, i := range f.intents {
		if i.id == id {
			for k, v := range metadata {
				i.metadata[k] = v
			}
		}
	}
	return nil
}

func (f *fakePayments) Checkout(_ context.Context, r model.CheckoutRequest) (string, string, error) {
	if f.failing {
		return "", "", model.ErrUpstream
	}
	f.checkouts = append(f.checkouts, r)
	return "https://pay/cs_new", "cs_new", nil
}

type fakeStore struct {
	homes    map[string]*model.Home
	passes   map[string]string
	expires  map[string]time.Time
	grants   map[string]int
	offers   map[string]string
	pairings map[string]string
	deleted  []string
	stats    []string
}

func newStore() *fakeStore {
	return &fakeStore{
		homes: map[string]*model.Home{}, passes: map[string]string{}, expires: map[string]time.Time{},
		grants: map[string]int{}, offers: map[string]string{}, pairings: map[string]string{},
	}
}

func (f *fakeStore) Home(_ context.Context, hash string) (*model.Home, error) {
	h := f.homes[hash]
	if h == nil {
		return nil, nil
	}
	c := *h
	c.Clients = slices.Clone(h.Clients)
	return &c, nil
}

func (f *fakeStore) SaveHome(_ context.Context, h model.Home) error {
	f.homes[h.Hash] = &h
	return nil
}

func (f *fakeStore) AddClient(_ context.Context, hash, client string, max int) (*model.Home, error) {
	h := f.homes[hash]
	if h == nil {
		return nil, model.ErrNoHub
	}
	if !slices.Contains(h.Clients, client) {
		if len(h.Clients) >= max {
			return nil, model.ErrTooManyPhones
		}
		h.Clients = append(h.Clients, client)
	}
	return f.Home(context.Background(), hash)
}

func (f *fakeStore) RemoveClient(_ context.Context, hash, client string) (*model.Home, error) {
	h := f.homes[hash]
	if h == nil {
		return nil, model.ErrNoHub
	}
	h.Clients = slices.DeleteFunc(h.Clients, func(c string) bool { return c == client })
	return f.Home(context.Background(), hash)
}

func (f *fakeStore) Grant(_ context.Context, home, passHash, day string, expires time.Time, max int) error {
	if f.grants[home+day] >= max {
		return model.ErrTooManyPasses
	}
	f.grants[home+day]++
	f.passes[passHash] = home
	f.expires[passHash] = expires
	return nil
}

func (f *fakeStore) Redeem(_ context.Context, passHash string, at time.Time) (string, error) {
	h, ok := f.passes[passHash]
	if !ok || at.After(f.expires[passHash]) {
		return "", model.ErrPassUsed
	}
	delete(f.passes, passHash)
	return h, nil
}

func (f *fakeStore) PutOffer(_ context.Context, id, sealed, _ string, _ time.Time) error {
	f.offers[id] = sealed
	return nil
}

func (f *fakeStore) Offer(_ context.Context, id string, _ time.Time) (string, error) {
	sealed, ok := f.offers[id]
	if !ok {
		return "", model.ErrNotFound
	}
	return sealed, nil
}

func (f *fakeStore) PutPairing(_ context.Context, homeID, request string, _ time.Time) error {
	f.pairings[homeID] = request
	return nil
}

func (f *fakeStore) DeleteSlots(_ context.Context, homeID, client string) error {
	f.deleted = append(f.deleted, homeID+"_c_"+client, homeID+"_r_"+client)
	return nil
}

func (f *fakeStore) AddStat(_ context.Context, home, platform, day string) error {
	f.stats = append(f.stats, home+"|"+platform+"|"+day)
	return nil
}

type fakeAuth struct {
	claims   map[string]map[string]any
	tokens   map[string]map[string]any
	signOuts []string
}

func (f *fakeAuth) SetClaims(_ context.Context, uid string, claims map[string]any) error {
	f.claims[uid] = claims
	return nil
}

func (f *fakeAuth) CustomToken(_ context.Context, uid string, claims map[string]any) (string, error) {
	f.tokens[uid] = claims
	return "token-" + uid, nil
}

func (f *fakeAuth) SignOut(_ context.Context, uid string) error {
	f.signOuts = append(f.signOuts, uid)
	return nil
}

type fakeBots struct{ human bool }

func (f *fakeBots) Verify(_ context.Context, token, _ string) (bool, error) {
	return f.human && token != "", nil
}

type world struct {
	t         *testing.T
	verifier  fakeVerifier
	payments  *fakePayments
	store     *fakeStore
	auth      *fakeAuth
	bots      *fakeBots
	freeUntil string
	at        time.Time
}

func newWorld(t *testing.T) *world {
	return &world{
		t:        t,
		verifier: fakeVerifier{ownerTok: {UID: uid, Email: email, Verified: true}},
		payments: &fakePayments{sessions: map[string]*intent{}},
		store:    newStore(),
		auth:     &fakeAuth{claims: map[string]map[string]any{}, tokens: map[string]map[string]any{}},
		bots:     &fakeBots{human: true},
		at:       now,
	}
}

var seed = base64.RawURLEncoding.EncodeToString(bytes.Repeat([]byte{1}, 32))

func (w *world) handler() http.Handler {
	signer, err := license.NewSigner(seed)
	if err != nil {
		w.t.Fatal(err)
	}
	clock := func() time.Time { return w.at }
	licenses := service.NewLicenses(w.payments, signer, "price_123", "https://famiro.example/api", w.freeUntil, clock)
	relay := service.NewRelay(w.store, w.auth, w.bots, clock)
	return New(w.verifier, licenses, relay)
}

type answer struct {
	status int
	body   map[string]any
}

func (w *world) call(path, token string, body any) answer {
	w.t.Helper()
	raw, err := json.Marshal(body)
	if err != nil {
		w.t.Fatal(err)
	}
	req := httptest.NewRequest(http.MethodPost, path, bytes.NewReader(raw))
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	rec := httptest.NewRecorder()
	w.handler().ServeHTTP(rec, req)
	var out map[string]any
	if err := json.Unmarshal(rec.Body.Bytes(), &out); err != nil && !strings.HasPrefix(rec.Header().Get("Content-Type"), "text/html") {
		w.t.Fatalf("%s: decode %q: %v", path, rec.Body.String(), err)
	}
	return answer{status: rec.Code, body: out}
}

func payload(t *testing.T, token any) map[string]any {
	t.Helper()
	part, _, _ := strings.Cut(token.(string), ".")
	raw, err := base64.RawURLEncoding.DecodeString(part)
	if err != nil {
		t.Fatal(err)
	}
	var out map[string]any
	if err := json.Unmarshal(raw, &out); err != nil {
		t.Fatal(err)
	}
	return out
}
