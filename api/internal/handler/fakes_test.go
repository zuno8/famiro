package handler

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"slices"
	"testing"
	"time"

	"github.com/zuno8/famiro/api/internal/model"
	"github.com/zuno8/famiro/api/internal/service"
)

const (
	uid      = "user1"
	email    = "user1@example.com"
	ownerTok = "owner"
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
	t        *testing.T
	verifier fakeVerifier
	store    *fakeStore
	auth     *fakeAuth
	bots     *fakeBots
	at       time.Time
}

func newWorld(t *testing.T) *world {
	return &world{
		t:        t,
		verifier: fakeVerifier{ownerTok: {UID: uid, Email: email, Verified: true}},
		store:    newStore(),
		auth:     &fakeAuth{claims: map[string]map[string]any{}, tokens: map[string]map[string]any{}},
		bots:     &fakeBots{human: true},
		at:       now,
	}
}

func (w *world) handler() http.Handler {
	clock := func() time.Time { return w.at }
	relay := service.NewRelay(w.store, w.auth, w.bots, clock)
	return New(w.verifier, relay)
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
	if err := json.Unmarshal(rec.Body.Bytes(), &out); err != nil {
		w.t.Fatalf("%s: decode %q: %v", path, rec.Body.String(), err)
	}
	return answer{status: rec.Code, body: out}
}
