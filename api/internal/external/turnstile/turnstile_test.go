package turnstile

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestVerify(t *testing.T) {
	var form map[string]string
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		form = map[string]string{"secret": r.Form.Get("secret"), "response": r.Form.Get("response"), "remoteip": r.Form.Get("remoteip")}
		if r.Form.Get("response") == "good" {
			_, _ = w.Write([]byte(`{"success":true}`))
			return
		}
		_, _ = w.Write([]byte(`{"success":false}`))
	}))
	defer server.Close()
	client := New("secret", server.Client()).WithURL(server.URL)

	ok, err := client.Verify(context.Background(), "good", "1.2.3.4")
	if err != nil || !ok || form["secret"] != "secret" || form["remoteip"] != "1.2.3.4" {
		t.Fatalf("good: %v %v %v", ok, err, form)
	}
	if ok, err := client.Verify(context.Background(), "bad", ""); err != nil || ok {
		t.Fatalf("bad: %v %v", ok, err)
	}
	form = nil
	if ok, err := client.Verify(context.Background(), "", ""); err != nil || ok || form != nil {
		t.Fatalf("empty token reached Cloudflare or passed: %v %v", ok, err)
	}
}
