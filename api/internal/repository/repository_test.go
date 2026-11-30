package repository

import (
	"context"
	"errors"
	"os"
	"slices"
	"testing"
	"time"

	"cloud.google.com/go/firestore"

	"github.com/zuno8/famiro/api/internal/model"
)

func newRepo(t *testing.T) *Repository {
	t.Helper()
	if os.Getenv("FIRESTORE_EMULATOR_HOST") == "" {
		t.Skip("needs the Firestore emulator (make test-emulator)")
	}
	db, err := firestore.NewClientWithDatabase(context.Background(), "demo-famiro", "(default)")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = db.Close() })
	return New(db)
}

func unique(t *testing.T) string { return t.Name() + "-" + time.Now().Format("150405.000000000") }

var at = time.Date(2026, 11, 30, 12, 0, 0, 0, time.UTC)

func TestRepository_HomeAndPhones(t *testing.T) {
	ctx := context.Background()
	r := newRepo(t)
	hash := unique(t)
	if h, err := r.Home(ctx, hash); err != nil || h != nil {
		t.Fatalf("missing home = %v, %v", h, err)
	}
	if err := r.SaveHome(ctx, model.Home{Hash: hash, UID: "u1", Clients: []string{}}); err != nil {
		t.Fatal(err)
	}
	if _, err := r.AddClient(ctx, hash, "p1", 2); err != nil {
		t.Fatal(err)
	}
	if _, err := r.AddClient(ctx, hash, "p1", 2); err != nil {
		t.Fatal(err)
	}
	h, err := r.AddClient(ctx, hash, "p2", 2)
	if err != nil || !slices.Equal(h.Clients, []string{"p1", "p2"}) || h.UID != "u1" {
		t.Fatalf("AddClient = %+v, %v", h, err)
	}
	if _, err := r.AddClient(ctx, hash, "p3", 2); !errors.Is(err, model.ErrTooManyPhones) {
		t.Fatalf("third phone: %v", err)
	}
	h, err = r.RemoveClient(ctx, hash, "p1")
	if err != nil || !slices.Equal(h.Clients, []string{"p2"}) {
		t.Fatalf("RemoveClient = %+v, %v", h, err)
	}
	if _, err := r.AddClient(ctx, unique(t)+"x", "p1", 2); !errors.Is(err, model.ErrNoHub) {
		t.Fatalf("unknown home: %v", err)
	}
}

func TestRepository_PassesWorkOnceAndCountPerDay(t *testing.T) {
	ctx := context.Background()
	r := newRepo(t)
	home := unique(t)
	if err := r.Grant(ctx, home, home+"-a", "2026-11-30", at.Add(time.Minute), 2); err != nil {
		t.Fatal(err)
	}
	if err := r.Grant(ctx, home, home+"-b", "2026-11-30", at.Add(time.Minute), 2); err != nil {
		t.Fatal(err)
	}
	if err := r.Grant(ctx, home, home+"-c", "2026-11-30", at.Add(time.Minute), 2); !errors.Is(err, model.ErrTooManyPasses) {
		t.Fatalf("third pass: %v", err)
	}
	if err := r.Grant(ctx, home, home+"-c", "2026-12-01", at.Add(time.Minute), 2); err != nil {
		t.Fatalf("next day: %v", err)
	}
	got, err := r.Redeem(ctx, home+"-a", at)
	if err != nil || got != home {
		t.Fatalf("Redeem = %q, %v", got, err)
	}
	if _, err := r.Redeem(ctx, home+"-a", at); !errors.Is(err, model.ErrPassUsed) {
		t.Fatalf("second use: %v", err)
	}
	if _, err := r.Redeem(ctx, home+"-b", at.Add(2*time.Minute)); !errors.Is(err, model.ErrPassUsed) {
		t.Fatalf("expired: %v", err)
	}
}

func TestRepository_OffersExpire(t *testing.T) {
	ctx := context.Background()
	r := newRepo(t)
	id := unique(t)
	if err := r.PutOffer(ctx, id, "sealed", "h", at.Add(5*time.Minute)); err != nil {
		t.Fatal(err)
	}
	if got, err := r.Offer(ctx, id, at); err != nil || got != "sealed" {
		t.Fatalf("Offer = %q, %v", got, err)
	}
	if _, err := r.Offer(ctx, id, at.Add(6*time.Minute)); !errors.Is(err, model.ErrNotFound) {
		t.Fatalf("expired: %v", err)
	}
	if _, err := r.Offer(ctx, id+"x", at); !errors.Is(err, model.ErrNotFound) {
		t.Fatalf("unknown: %v", err)
	}
}

func TestRepository_MailboxWrites(t *testing.T) {
	ctx := context.Background()
	r := newRepo(t)
	homeID := unique(t)
	if err := r.PutPairing(ctx, homeID, `{"pub":"k"}`, at); err != nil {
		t.Fatal(err)
	}
	snap, err := r.db.Collection(mailbox).Doc(homeID + "_p").Get(ctx)
	if err != nil || snap.Data()["env"] != `{"pub":"k"}` {
		t.Fatalf("pairing slot = %v, %v", snap.Data(), err)
	}
	for _, id := range []string{homeID + "_c_p1", homeID + "_r_p1"} {
		if _, err := r.db.Collection(mailbox).Doc(id).Set(ctx, map[string]any{"env": "x"}); err != nil {
			t.Fatal(err)
		}
	}
	if err := r.DeleteSlots(ctx, homeID, "p1"); err != nil {
		t.Fatal(err)
	}
	for _, id := range []string{homeID + "_c_p1", homeID + "_r_p1"} {
		if _, err := r.db.Collection(mailbox).Doc(id).Get(ctx); !notFound(err) {
			t.Fatalf("%s still there: %v", id, err)
		}
	}
	if err := r.AddStat(ctx, "h", "ios", "2026-11-30"); err != nil {
		t.Fatal(err)
	}
}
