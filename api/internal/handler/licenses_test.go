package handler

import (
	"reflect"
	"strconv"
	"testing"
	"time"

	"github.com/zuno8/famiro/api/internal/model"
)

var checkoutBody = map[string]any{"home": home, "platforms": map[string]any{"ios": 2, "android": 1, "other": 0}, "locale": "ja"}

func TestCheckout_CreatesTheSession(t *testing.T) {
	w := newWorld(t)
	got := w.call("/api/checkout", ownerTok, checkoutBody)
	if got.status != 200 || got.body["url"] != "https://pay/cs_new" || got.body["session"] != "cs_new" {
		t.Fatalf("answer = %+v", got)
	}
	want := model.CheckoutRequest{
		PriceID:         "price_123",
		UID:             uid,
		Email:           email,
		Locale:          "ja",
		SuccessURL:      "https://famiro.example/api/done?session={CHECKOUT_SESSION_ID}",
		CancelURL:       "https://famiro.example/api/cancel",
		Metadata:        map[string]string{"uid": uid, "home": home, "ios": "2", "android": "1", "other": "0"},
		StatementSuffix: "FAMIRO",
	}
	if !reflect.DeepEqual(w.payments.checkouts, []model.CheckoutRequest{want}) {
		t.Fatalf("checkout = %+v", w.payments.checkouts)
	}
}

func TestCheckout_LocaleDefaultsToAuto(t *testing.T) {
	w := newWorld(t)
	w.call("/api/checkout", ownerTok, map[string]any{"home": home, "platforms": map[string]any{"ios": 0, "android": 0, "other": 1}})
	if w.payments.checkouts[0].Locale != "auto" {
		t.Fatalf("locale = %s", w.payments.checkouts[0].Locale)
	}
}

func TestCheckout_RefusesAnAccountThatAlreadyPaid(t *testing.T) {
	w := newWorld(t)
	w.payments.paid(map[string]string{"home": home}, false)
	got := w.call("/api/checkout", ownerTok, checkoutBody)
	if got.status != 409 || got.body["error"] != "already_paid" || len(w.payments.checkouts) != 0 {
		t.Fatalf("answer = %+v, checkouts = %d", got, len(w.payments.checkouts))
	}
}

func TestCheckout_LetsARefundedAccountBuyAgain(t *testing.T) {
	w := newWorld(t)
	w.payments.paid(map[string]string{"home": home}, true)
	if got := w.call("/api/checkout", ownerTok, checkoutBody); got.status != 200 {
		t.Fatalf("answer = %+v", got)
	}
}

func TestCheckout_RefusesBadBodies(t *testing.T) {
	for _, body := range []any{
		map[string]any{"platforms": map[string]any{"ios": 1, "android": 0, "other": 0}},
		map[string]any{"home": "short", "platforms": map[string]any{"ios": 1, "android": 0, "other": 0}},
		map[string]any{"home": home},
		map[string]any{"home": home, "platforms": map[string]any{"ios": -1, "android": 0, "other": 0}},
		map[string]any{"home": home, "platforms": map[string]any{"ios": 1.5, "android": 0, "other": 0}},
		map[string]any{"home": home, "platforms": map[string]any{"ios": 1, "android": 0}},
		map[string]any{"home": home, "platforms": map[string]any{"ios": 1, "android": 0, "other": 0}, "locale": "fr"},
		[]int{1},
	} {
		w := newWorld(t)
		got := w.call("/api/checkout", ownerTok, body)
		if got.status != 400 || got.body["error"] != "bad_request" || len(w.payments.checkouts) != 0 {
			t.Errorf("%v: answer = %+v", body, got)
		}
	}
}

func TestCheckout_AnswersBadGatewayWhenStripeFails(t *testing.T) {
	w := newWorld(t)
	w.payments.failing = true
	if got := w.call("/api/checkout", ownerTok, checkoutBody); got.status != 502 {
		t.Fatalf("answer = %+v", got)
	}
}

func TestLicense_BindsTheFirstHomeAndIssuesAPaidLicense(t *testing.T) {
	w := newWorld(t)
	i := w.payments.paid(map[string]string{}, false)
	got := w.call("/api/license", ownerTok, map[string]any{"home": home})
	if got.status != 200 {
		t.Fatalf("answer = %+v", got)
	}
	want := map[string]any{"home": home, "product": "famiro", "state": "paid", "issued": float64(now.UnixMilli())}
	if p := payload(t, got.body["license"]); !reflect.DeepEqual(p, want) {
		t.Fatalf("payload = %v", p)
	}
	if i.metadata["home"] != home || len(w.payments.updates) != 1 {
		t.Fatalf("metadata = %v, updates = %v", i.metadata, w.payments.updates)
	}
}

func TestLicense_SameHomeLeavesStripeAlone(t *testing.T) {
	w := newWorld(t)
	w.payments.paid(map[string]string{"home": home}, false)
	if got := w.call("/api/license", ownerTok, map[string]any{"home": home}); got.status != 200 || len(w.payments.updates) != 0 {
		t.Fatalf("answer = %+v, updates = %v", got, w.payments.updates)
	}
}

func TestLicense_AnotherHomeWithoutMoveIsMoved(t *testing.T) {
	w := newWorld(t)
	w.payments.paid(map[string]string{"home": home}, false)
	if got := w.call("/api/license", ownerTok, map[string]any{"home": otherHome}); got.status != 409 || got.body["error"] != "moved" {
		t.Fatalf("answer = %+v", got)
	}
}

func TestLicense_OneMovePer30Days(t *testing.T) {
	w := newWorld(t)
	movedAt := now.Add(-29 * 24 * time.Hour).UnixMilli()
	w.payments.paid(map[string]string{"home": home, "moved_at": strconv.FormatInt(movedAt, 10)}, false)
	got := w.call("/api/license", ownerTok, map[string]any{"home": otherHome, "move": true})
	next := float64(time.UnixMilli(movedAt).Add(30 * 24 * time.Hour).UnixMilli())
	if got.status != 429 || got.body["error"] != "move_limit" || got.body["next"] != next || len(w.payments.updates) != 0 {
		t.Fatalf("answer = %+v", got)
	}
}

func TestLicense_MovesAfter30Days(t *testing.T) {
	w := newWorld(t)
	movedAt := now.Add(-31 * 24 * time.Hour).UnixMilli()
	i := w.payments.paid(map[string]string{"home": home, "moved_at": strconv.FormatInt(movedAt, 10)}, false)
	got := w.call("/api/license", ownerTok, map[string]any{"home": otherHome, "move": true})
	if got.status != 200 || payload(t, got.body["license"])["home"] != otherHome {
		t.Fatalf("answer = %+v", got)
	}
	if i.metadata["home"] != otherHome || i.metadata["moved_at"] != strconv.FormatInt(now.UnixMilli(), 10) {
		t.Fatalf("metadata = %v", i.metadata)
	}
}

func TestLicense_MovesAPurchaseThatNeverMoved(t *testing.T) {
	w := newWorld(t)
	i := w.payments.paid(map[string]string{"home": home}, false)
	if got := w.call("/api/license", ownerTok, map[string]any{"home": otherHome, "move": true}); got.status != 200 || i.metadata["home"] != otherHome {
		t.Fatalf("answer = %+v", got)
	}
}

func TestLicense_NeverCountsARefund(t *testing.T) {
	w := newWorld(t)
	w.payments.paid(map[string]string{"home": home}, true)
	if got := w.call("/api/license", ownerTok, map[string]any{"home": home}); got.status != 402 || got.body["error"] != "not_paid" {
		t.Fatalf("answer = %+v", got)
	}
}

func TestLicense_TakesTheFirstPurchaseNotRefunded(t *testing.T) {
	w := newWorld(t)
	w.payments.paid(map[string]string{"home": home}, true)
	w.payments.paid(map[string]string{"home": home}, false)
	if got := w.call("/api/license", ownerTok, map[string]any{"home": home}); got.status != 200 {
		t.Fatalf("answer = %+v", got)
	}
}

func TestLicense_FindsThePurchaseByCheckoutSession(t *testing.T) {
	w := newWorld(t)
	w.payments.sessions["cs_1"] = &intent{id: "pi_9", uid: uid, metadata: map[string]string{}}
	if got := w.call("/api/license", ownerTok, map[string]any{"home": home, "session": "cs_1"}); got.status != 200 || w.payments.searches != 0 {
		t.Fatalf("answer = %+v, searches = %d", got, w.payments.searches)
	}
}

func TestLicense_FreeUntilTheLastDay(t *testing.T) {
	w := newWorld(t)
	w.freeUntil = "2027-06-30"
	w.at = time.Date(2027, 6, 30, 23, 59, 0, 0, time.UTC)
	got := w.call("/api/license", ownerTok, map[string]any{"home": home})
	want := map[string]any{"home": home, "product": "famiro", "state": "free", "until": "2027-06-30", "issued": float64(w.at.UnixMilli())}
	if p := payload(t, got.body["license"]); got.status != 200 || !reflect.DeepEqual(p, want) {
		t.Fatalf("answer = %+v, payload = %v", got, p)
	}
	w.at = time.Date(2027, 7, 1, 0, 0, 0, 0, time.UTC)
	if got := w.call("/api/license", ownerTok, map[string]any{"home": home}); got.status != 402 {
		t.Fatalf("after the free period: %+v", got)
	}
}

func TestLicense_APurchaseIsPaidDuringTheFreePeriod(t *testing.T) {
	w := newWorld(t)
	w.freeUntil = "2027-06-30"
	w.payments.paid(map[string]string{"home": home}, false)
	got := w.call("/api/license", ownerTok, map[string]any{"home": home})
	if p := payload(t, got.body["license"]); p["state"] != "paid" {
		t.Fatalf("payload = %v", p)
	}
}

func TestLicense_RefusesBadBodies(t *testing.T) {
	for _, body := range []any{
		map[string]any{},
		map[string]any{"home": 1},
		map[string]any{"home": home, "session": "nope"},
		map[string]any{"home": home, "session": 1},
	} {
		w := newWorld(t)
		if got := w.call("/api/license", ownerTok, body); got.status != 400 {
			t.Errorf("%v: answer = %+v", body, got)
		}
	}
}

func TestSignIn_IsRequiredAndChecked(t *testing.T) {
	w := newWorld(t)
	w.verifier["unverified"] = model.Account{UID: uid, Email: email}
	w.verifier["phone"] = model.Account{UID: "phone1", Client: "phone1", Home: home}
	w.verifier["odd"] = model.Account{UID: "a'b", Email: email, Verified: true}
	cases := map[string]int{"": 401, "nope": 401, "unverified": 403, "phone": 401, "odd": 401}
	for token, status := range cases {
		if got := w.call("/api/license", token, map[string]any{"home": home}); got.status != status {
			t.Errorf("token %q: answer = %+v, want %d", token, got, status)
		}
	}
	if w.payments.searches != 0 {
		t.Fatalf("searched Stripe %d times for a refused caller", w.payments.searches)
	}
}
