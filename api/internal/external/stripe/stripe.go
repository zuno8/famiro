// Package stripe is the small part of the Stripe API famiro uses: one-time Checkout and the payment it creates.
package stripe

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/url"
	"strings"

	"github.com/zuno8/famiro/api/internal/model"
)

const api = "https://api.stripe.com/v1"

type Client struct {
	key  string
	base string
	http *http.Client
}

func New(key string, httpClient *http.Client) *Client {
	return &Client{key: key, base: api, http: httpClient}
}

// WithBase points the client at a fake server in tests.
func (c *Client) WithBase(base string) *Client {
	c.base = base
	return c
}

type paymentIntent struct {
	ID           string            `json:"id"`
	Metadata     map[string]string `json:"metadata"`
	LatestCharge json.RawMessage   `json:"latest_charge"`
}

type checkoutSession struct {
	ID                string          `json:"id"`
	URL               string          `json:"url"`
	ClientReferenceID string          `json:"client_reference_id"`
	PaymentStatus     string          `json:"payment_status"`
	PaymentIntent     json.RawMessage `json:"payment_intent"`
}

// Purchases lists the account's successful payments, from one Checkout session when given, else by search; refunded
// ones are left out.
func (c *Client) Purchases(ctx context.Context, uid, session string) ([]model.Purchase, error) {
	intents, err := c.intents(ctx, uid, session)
	if err != nil {
		return nil, err
	}
	var out []model.Purchase
	for _, intent := range intents {
		if refunded(intent.LatestCharge) {
			continue
		}
		out = append(out, model.Purchase{ID: intent.ID, Metadata: intent.Metadata})
	}
	return out, nil
}

func (c *Client) intents(ctx context.Context, uid, session string) ([]paymentIntent, error) {
	if session != "" {
		var s checkoutSession
		params := url.Values{"expand[]": {"payment_intent.latest_charge"}}
		if err := c.call(ctx, http.MethodGet, "/checkout/sessions/"+url.PathEscape(session), params, &s); err != nil {
			return nil, err
		}
		if s.ClientReferenceID != uid || s.PaymentStatus != "paid" {
			return nil, nil
		}
		var intent paymentIntent
		if err := json.Unmarshal(s.PaymentIntent, &intent); err != nil || intent.ID == "" {
			return nil, nil
		}
		return []paymentIntent{intent}, nil
	}
	var result struct {
		Data []paymentIntent `json:"data"`
	}
	params := url.Values{
		"query":    {fmt.Sprintf("metadata['uid']:'%s' AND status:'succeeded'", uid)},
		"expand[]": {"data.latest_charge"},
	}
	if err := c.call(ctx, http.MethodGet, "/payment_intents/search", params, &result); err != nil {
		return nil, err
	}
	return result.Data, nil
}

func refunded(charge json.RawMessage) bool {
	var c struct {
		Refunded *bool `json:"refunded"`
	}
	if err := json.Unmarshal(charge, &c); err != nil || c.Refunded == nil {
		return true
	}
	return *c.Refunded
}

func (c *Client) SetMetadata(ctx context.Context, id string, metadata map[string]string) error {
	form := url.Values{}
	for key, value := range metadata {
		form.Set("metadata["+key+"]", value)
	}
	return c.call(ctx, http.MethodPost, "/payment_intents/"+url.PathEscape(id), form, nil)
}

func (c *Client) Checkout(ctx context.Context, r model.CheckoutRequest) (sessionURL, id string, err error) {
	form := url.Values{
		"mode":                    {"payment"},
		"line_items[0][price]":    {r.PriceID},
		"line_items[0][quantity]": {"1"},
		"client_reference_id":     {r.UID},
		"customer_email":          {r.Email},
		"locale":                  {r.Locale},
		"success_url":             {r.SuccessURL},
		"cancel_url":              {r.CancelURL},
		"payment_intent_data[statement_descriptor_suffix]": {r.StatementSuffix},
	}
	for key, value := range r.Metadata {
		form.Set("metadata["+key+"]", value)
		form.Set("payment_intent_data[metadata]["+key+"]", value)
	}
	var s checkoutSession
	if err := c.call(ctx, http.MethodPost, "/checkout/sessions", form, &s); err != nil {
		return "", "", err
	}
	return s.URL, s.ID, nil
}

func (c *Client) call(ctx context.Context, method, path string, params url.Values, out any) error {
	target := c.base + path
	var body *strings.Reader
	if method == http.MethodGet {
		target += "?" + params.Encode()
		body = strings.NewReader("")
	} else {
		body = strings.NewReader(params.Encode())
	}
	req, err := http.NewRequestWithContext(ctx, method, target, body)
	if err != nil {
		return fmt.Errorf("%w: build %s %s: %w", model.ErrUpstream, method, path, err)
	}
	req.Header.Set("Authorization", "Bearer "+c.key)
	if method != http.MethodGet {
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	}
	resp, err := c.http.Do(req)
	if err != nil {
		return fmt.Errorf("%w: %s %s: %w", model.ErrUpstream, method, path, err)
	}
	defer resp.Body.Close() //nolint:errcheck // response body close error is irrelevant
	if resp.StatusCode/100 != 2 {
		return fmt.Errorf("%w: %s %s: %d", model.ErrUpstream, method, path, resp.StatusCode)
	}
	if out == nil {
		return nil
	}
	if err := json.NewDecoder(resp.Body).Decode(out); err != nil {
		return fmt.Errorf("%w: decode %s %s: %w", model.ErrUpstream, method, path, err)
	}
	return nil
}
