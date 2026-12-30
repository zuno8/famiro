package handler

import (
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"os"
	"reflect"
	"slices"
	"testing"
	"time"

	"github.com/zuno8/famiro/api/internal/model"
)

const homeID = "MzMzMzMzMzMzMzMzMzMzMw"

var homeHash = model.HomeHash(homeID)

func vectorClient(t *testing.T) (pub, id string) {
	t.Helper()
	raw, err := os.ReadFile("../../../docs/vectors.json")
	if err != nil {
		t.Fatal(err)
	}
	var v map[string]string
	if err := json.Unmarshal(raw, &v); err != nil {
		t.Fatal(err)
	}
	return v["clientPublic"], v["clientId"]
}

func pairingRequest(pub string) string {
	return `{"pub":"` + pub + `","env":{"v":1}}`
}

// registered is a world where the owner registered the hub and holds a token with its claims.
func registered(t *testing.T) *world {
	w := newWorld(t)
	if got := w.call("/api/hub", ownerTok, map[string]any{"home": homeHash, "turnstile": "ok"}); got.status != 200 {
		t.Fatalf("register: %+v", got)
	}
	w.verifier[ownerTok] = model.Account{UID: uid, Email: email, Verified: true, Home: homeHash}
	return w
}

func (w *world) pass() string {
	w.t.Helper()
	got := w.call("/api/grant", ownerTok, nil)
	if got.status != 200 {
		w.t.Fatalf("grant: %+v", got)
	}
	return got.body["pass"].(string)
}

func TestHub_RegisterSetsTheOwnerClaims(t *testing.T) {
	w := registered(t)
	want := map[string]any{"home": homeHash, "clients": []string{}}
	if !reflect.DeepEqual(w.auth.claims[uid], want) {
		t.Fatalf("claims = %v", w.auth.claims[uid])
	}
}

func TestHub_RegisterNeedsTheBotCheck(t *testing.T) {
	w := newWorld(t)
	w.bots.human = false
	if got := w.call("/api/hub", ownerTok, map[string]any{"home": homeHash, "turnstile": "x"}); got.status != 403 || got.body["error"] != "bot_check" {
		t.Fatalf("answer = %+v", got)
	}
	if len(w.auth.claims) != 0 {
		t.Fatalf("claims set: %v", w.auth.claims)
	}
}

func TestSignIn_IsRequiredAndChecked(t *testing.T) {
	w := newWorld(t)
	w.verifier["unverified"] = model.Account{UID: uid, Email: email}
	w.verifier["phone"] = model.Account{UID: "phone1", Client: "phone1", Home: homeHash}
	cases := map[string]int{"": 401, "nope": 401, "unverified": 403, "phone": 401}
	for token, status := range cases {
		if got := w.call("/api/hub", token, map[string]any{"home": homeHash, "turnstile": "ok"}); got.status != status {
			t.Errorf("token %q: answer = %+v, want %d", token, got, status)
		}
	}
	if len(w.auth.claims) != 0 {
		t.Fatalf("claims set: %v", w.auth.claims)
	}
}

func TestHub_RefusesBadBodies(t *testing.T) {
	for _, body := range []any{map[string]any{}, map[string]any{"home": 1}, map[string]any{"home": "short"}, []int{1}} {
		if got := newWorld(t).call("/api/hub", ownerTok, body); got.status != 400 || got.body["error"] != "bad_request" {
			t.Errorf("%v: answer = %+v", body, got)
		}
	}
}

func TestHub_AnotherAccountTakesOverAndKeepsThePhones(t *testing.T) {
	w := registered(t)
	w.store.homes[homeHash].Clients = []string{"p1"}
	w.verifier["other"] = model.Account{UID: "user2", Email: "b@example.com", Verified: true}
	if got := w.call("/api/hub", "other", map[string]any{"home": homeHash, "turnstile": "ok"}); got.status != 200 {
		t.Fatalf("answer = %+v", got)
	}
	if w.auth.claims[uid] != nil || !reflect.DeepEqual(w.auth.claims["user2"], map[string]any{"home": homeHash, "clients": []string{"p1"}}) {
		t.Fatalf("claims = %v", w.auth.claims)
	}
	if got := w.call("/api/grant", ownerTok, nil); got.status != 403 || got.body["error"] != "no_hub" {
		t.Fatalf("old owner grant: %+v", got)
	}
}

func TestGrant_NeedsARegisteredHub(t *testing.T) {
	w := newWorld(t)
	if got := w.call("/api/grant", ownerTok, nil); got.status != 403 || got.body["error"] != "no_hub" {
		t.Fatalf("answer = %+v", got)
	}
}

func TestGrant_TenPassesADay(t *testing.T) {
	w := registered(t)
	for range 10 {
		w.pass()
	}
	if got := w.call("/api/grant", ownerTok, nil); got.status != 429 || got.body["error"] != "too_many_passes" {
		t.Fatalf("answer = %+v", got)
	}
}

func TestToken_PairsAPhone(t *testing.T) {
	w := registered(t)
	pub, client := vectorClient(t)
	request := pairingRequest(pub)
	got := w.call("/api/token", "", map[string]any{"pass": w.pass(), "home": homeID, "request": request, "platform": "android"})
	if got.status != 200 || got.body["token"] != "token-"+client {
		t.Fatalf("answer = %+v", got)
	}
	if !reflect.DeepEqual(w.auth.tokens[client], map[string]any{"home": homeHash, "client": client}) {
		t.Fatalf("phone claims = %v", w.auth.tokens[client])
	}
	if !reflect.DeepEqual(w.auth.claims[uid], map[string]any{"home": homeHash, "clients": []string{client}}) {
		t.Fatalf("owner claims = %v", w.auth.claims[uid])
	}
	if w.store.pairings[homeID] != request {
		t.Fatalf("pairing slot = %q", w.store.pairings[homeID])
	}
	if !slices.Equal(w.store.stats, []string{homeHash + "|android|" + now.Format(time.DateOnly)}) {
		t.Fatalf("stats = %v", w.store.stats)
	}
}

func TestToken_APassWorksOnce(t *testing.T) {
	w := registered(t)
	pub, _ := vectorClient(t)
	body := map[string]any{"pass": w.pass(), "home": homeID, "request": pairingRequest(pub), "platform": "ios"}
	w.call("/api/token", "", body)
	if got := w.call("/api/token", "", body); got.status != 410 || got.body["error"] != "pass_used" {
		t.Fatalf("answer = %+v", got)
	}
}

func TestToken_AnExpiredPassIsRefused(t *testing.T) {
	w := registered(t)
	pub, _ := vectorClient(t)
	pass := w.pass()
	w.at = w.at.Add(5*time.Minute + time.Second)
	if got := w.call("/api/token", "", map[string]any{"pass": pass, "home": homeID, "request": pairingRequest(pub), "platform": "ios"}); got.status != 410 {
		t.Fatalf("answer = %+v", got)
	}
}

func TestToken_APassForAnotherHomeIsRefused(t *testing.T) {
	w := registered(t)
	pub, _ := vectorClient(t)
	got := w.call("/api/token", "", map[string]any{"pass": w.pass(), "home": "NDQ0NDQ0NDQ0NDQ0NDQ0NA", "request": pairingRequest(pub), "platform": "ios"})
	if got.status != 410 || len(w.auth.tokens) != 0 {
		t.Fatalf("answer = %+v, tokens = %v", got, w.auth.tokens)
	}
}

func TestToken_ThirtyPhonesAtMost(t *testing.T) {
	w := registered(t)
	for i := range 30 {
		w.store.homes[homeHash].Clients = append(w.store.homes[homeHash].Clients, "p"+string(rune('A'+i)))
	}
	pub, _ := vectorClient(t)
	if got := w.call("/api/token", "", map[string]any{"pass": w.pass(), "home": homeID, "request": pairingRequest(pub), "platform": "ios"}); got.status != 409 || got.body["error"] != "too_many_phones" {
		t.Fatalf("answer = %+v", got)
	}
}

func TestToken_RefusesBadBodies(t *testing.T) {
	pub, _ := vectorClient(t)
	short := base64.RawURLEncoding.EncodeToString([]byte("short"))
	for _, body := range []map[string]any{
		{"pass": "p", "home": "bad", "request": pairingRequest(pub), "platform": "ios"},
		{"pass": "p", "home": homeID, "request": pairingRequest(pub), "platform": "windows"},
		{"pass": "", "home": homeID, "request": pairingRequest(pub), "platform": "ios"},
		{"pass": "p", "home": homeID, "request": "{", "platform": "ios"},
		{"pass": "p", "home": homeID, "request": pairingRequest(short), "platform": "ios"},
	} {
		w := registered(t)
		if got := w.call("/api/token", "", body); got.status != 400 {
			t.Errorf("%v: answer = %+v", body, got)
		}
	}
}

func TestOffer_PublishedByTheHubAndReadBehindTheBotCheck(t *testing.T) {
	w := registered(t)
	id := base64.RawURLEncoding.EncodeToString(sha256.New().Sum(nil)[:16])
	if got := w.call("/api/offer/publish", ownerTok, map[string]any{"id": id, "sealed": "sealed-offer"}); got.status != 200 {
		t.Fatalf("publish: %+v", got)
	}
	if got := w.call("/api/offer", "", map[string]any{"id": id, "turnstile": "ok"}); got.status != 200 || got.body["sealed"] != "sealed-offer" {
		t.Fatalf("read: %+v", got)
	}
	w.bots.human = false
	if got := w.call("/api/offer", "", map[string]any{"id": id, "turnstile": "ok"}); got.status != 403 {
		t.Fatalf("bot: %+v", got)
	}
	w.bots.human = true
	if got := w.call("/api/offer", "", map[string]any{"id": "AAAAAAAAAAAAAAAAAAAAAA", "turnstile": "ok"}); got.status != 404 {
		t.Fatalf("unknown: %+v", got)
	}
}

func TestOffer_PublishNeedsTheHub(t *testing.T) {
	w := newWorld(t)
	if got := w.call("/api/offer/publish", ownerTok, map[string]any{"id": "AAAAAAAAAAAAAAAAAAAAAA", "sealed": "x"}); got.status != 403 {
		t.Fatalf("answer = %+v", got)
	}
}

func TestRevoke_RemovesThePhoneEverywhere(t *testing.T) {
	w := registered(t)
	w.store.homes[homeHash].Clients = []string{"p1", "p2"}
	if got := w.call("/api/revoke", ownerTok, map[string]any{"home": homeID, "client": "p1"}); got.status != 200 {
		t.Fatalf("answer = %+v", got)
	}
	if !reflect.DeepEqual(w.auth.claims[uid], map[string]any{"home": homeHash, "clients": []string{"p2"}}) {
		t.Fatalf("claims = %v", w.auth.claims[uid])
	}
	if !slices.Equal(w.auth.signOuts, []string{"p1"}) || !slices.Equal(w.store.deleted, []string{homeID + "_c_p1", homeID + "_r_p1"}) {
		t.Fatalf("signOuts = %v, deleted = %v", w.auth.signOuts, w.store.deleted)
	}
}

func TestRevoke_OnlyForTheOwnersOwnHome(t *testing.T) {
	w := registered(t)
	if got := w.call("/api/revoke", ownerTok, map[string]any{"home": "NDQ0NDQ0NDQ0NDQ0NDQ0NA", "client": "p1"}); got.status != 403 {
		t.Fatalf("answer = %+v", got)
	}
	if len(w.store.deleted) != 0 {
		t.Fatalf("deleted = %v", w.store.deleted)
	}
}
