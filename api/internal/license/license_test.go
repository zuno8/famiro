package license

import (
	"encoding/json"
	"os"
	"testing"
)

func vectors(t *testing.T) map[string]string {
	t.Helper()
	raw, err := os.ReadFile("../../../docs/vectors.json")
	if err != nil {
		t.Fatal(err)
	}
	var v map[string]string
	if err := json.Unmarshal(raw, &v); err != nil {
		t.Fatal(err)
	}
	return v
}

func TestSign_MatchesTheKotlinCoreVector(t *testing.T) {
	v := vectors(t)
	signer, err := NewSigner(v["licenseSeed"])
	if err != nil {
		t.Fatal(err)
	}
	home := "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
	got, err := signer.Sign(home, Free, "2027-06-30", 1763870000000)
	if err != nil {
		t.Fatal(err)
	}
	if got != v["license"] {
		t.Fatalf("license = %s\nwant %s", got, v["license"])
	}
}

func TestSign_PaidOmitsUntil(t *testing.T) {
	signer, err := NewSigner(vectors(t)["licenseSeed"])
	if err != nil {
		t.Fatal(err)
	}
	got, err := signer.Sign("h", Paid, "", 1)
	if err != nil {
		t.Fatal(err)
	}
	want := b64([]byte(`{"home":"h","product":"famiro","state":"paid","issued":1}`))
	if got[:len(want)] != want {
		t.Fatalf("payload = %s, want %s", got[:len(want)], want)
	}
}

func TestHomeHash_MatchesTheKotlinCoreVector(t *testing.T) {
	v := vectors(t)
	if got := HomeHash(v["homeId"]); got != v["homeHash"] {
		t.Fatalf("HomeHash = %s, want %s", got, v["homeHash"])
	}
}

func TestNewSigner_RefusesABadSeed(t *testing.T) {
	for _, seed := range []string{"", "!!!", b64([]byte("short"))} {
		if _, err := NewSigner(seed); err == nil {
			t.Errorf("NewSigner(%q) accepted", seed)
		}
	}
}
