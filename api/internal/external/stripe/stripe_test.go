package stripe

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"net/url"
	"reflect"
	"testing"

	"github.com/zuno8/famiro/api/internal/model"
)

type recorded struct {
	method, path string
	params       url.Values
	auth         string
}

func fake(t *testing.T, status int, body string) (*Client, *[]recorded) {
	t.Helper()
	var calls []recorded
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if err := r.ParseForm(); err != nil {
			t.Fatal(err)
		}
		params := r.Form
		calls = append(calls, recorded{r.Method, r.URL.Path, params, r.Header.Get("Authorization")})
		w.WriteHeader(status)
		_, _ = w.Write([]byte(body))
	}))
	t.Cleanup(server.Close)
	return New("sk_test_fake", server.Client()).WithBase(server.URL), &calls
}

func TestCheckout_SendsTheExactFormFields(t *testing.T) {
	client, calls := fake(t, 200, `{"id":"cs_new","url":"https://pay/cs_new"}`)
	u, id, err := client.Checkout(context.Background(), model.CheckoutRequest{
		PriceID: "price_123", UID: "user1", Email: "u@example.com", Locale: "ja",
		SuccessURL: "https://x/done?session={CHECKOUT_SESSION_ID}", CancelURL: "https://x/cancel",
		Metadata: map[string]string{"uid": "user1", "home": "h"}, StatementSuffix: "FAMIRO",
	})
	if err != nil || u != "https://pay/cs_new" || id != "cs_new" {
		t.Fatalf("Checkout = %q %q %v", u, id, err)
	}
	want := url.Values{
		"mode":                                {"payment"},
		"line_items[0][price]":                {"price_123"},
		"line_items[0][quantity]":             {"1"},
		"client_reference_id":                 {"user1"},
		"customer_email":                      {"u@example.com"},
		"locale":                              {"ja"},
		"success_url":                         {"https://x/done?session={CHECKOUT_SESSION_ID}"},
		"cancel_url":                          {"https://x/cancel"},
		"metadata[uid]":                       {"user1"},
		"metadata[home]":                      {"h"},
		"payment_intent_data[metadata][uid]":  {"user1"},
		"payment_intent_data[metadata][home]": {"h"},
		"payment_intent_data[statement_descriptor_suffix]": {"FAMIRO"},
	}
	got := (*calls)[0]
	if got.method != "POST" || got.path != "/checkout/sessions" || got.auth != "Bearer sk_test_fake" || !reflect.DeepEqual(got.params, want) {
		t.Fatalf("call = %+v", got)
	}
}

func TestPurchases_SearchesSucceededPaymentsAndSkipsRefunds(t *testing.T) {
	client, calls := fake(t, 200, `{"data":[
		{"id":"pi_1","metadata":{"home":"h"},"latest_charge":{"refunded":true}},
		{"id":"pi_2","metadata":{"home":"h"},"latest_charge":{"refunded":false}},
		{"id":"pi_3","metadata":{},"latest_charge":"ch_unexpanded"}]}`)
	got, err := client.Purchases(context.Background(), "user1", "")
	if err != nil || len(got) != 1 || got[0].ID != "pi_2" {
		t.Fatalf("Purchases = %+v %v", got, err)
	}
	call := (*calls)[0]
	if call.path != "/payment_intents/search" || call.params.Get("query") != `metadata['uid']:'user1' AND status:'succeeded'` || call.params.Get("expand[]") != "data.latest_charge" {
		t.Fatalf("call = %+v", call)
	}
}

func TestPurchases_ReadsOneCheckoutSession(t *testing.T) {
	client, calls := fake(t, 200, `{"id":"cs_1","client_reference_id":"user1","payment_status":"paid",
		"payment_intent":{"id":"pi_1","metadata":{},"latest_charge":{"refunded":false}}}`)
	got, err := client.Purchases(context.Background(), "user1", "cs_1")
	if err != nil || len(got) != 1 {
		t.Fatalf("Purchases = %+v %v", got, err)
	}
	if call := (*calls)[0]; call.path != "/checkout/sessions/cs_1" || call.params.Get("expand[]") != "payment_intent.latest_charge" {
		t.Fatalf("call = %+v", call)
	}
}

func TestPurchases_IgnoresASessionOfAnotherUidOrUnpaid(t *testing.T) {
	for _, body := range []string{
		`{"client_reference_id":"other","payment_status":"paid","payment_intent":{"id":"pi_1","latest_charge":{"refunded":false}}}`,
		`{"client_reference_id":"user1","payment_status":"unpaid","payment_intent":{"id":"pi_1","latest_charge":{"refunded":false}}}`,
	} {
		client, _ := fake(t, 200, body)
		if got, err := client.Purchases(context.Background(), "user1", "cs_1"); err != nil || len(got) != 0 {
			t.Errorf("%s: Purchases = %+v %v", body, got, err)
		}
	}
}

func TestCall_FailureIsUpstream(t *testing.T) {
	client, _ := fake(t, 500, `{}`)
	if _, err := client.Purchases(context.Background(), "user1", ""); !errors.Is(err, model.ErrUpstream) {
		t.Fatalf("err = %v", err)
	}
}

func TestSetMetadata_PostsMetadataFields(t *testing.T) {
	client, calls := fake(t, 200, `{}`)
	if err := client.SetMetadata(context.Background(), "pi_1", map[string]string{"home": "h"}); err != nil {
		t.Fatal(err)
	}
	if call := (*calls)[0]; call.path != "/payment_intents/pi_1" || !reflect.DeepEqual(call.params, url.Values{"metadata[home]": {"h"}}) {
		t.Fatalf("call = %+v", call)
	}
}
