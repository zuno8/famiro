// Package turnstile checks a Cloudflare Turnstile token, the bot check where a script could start.
package turnstile

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/url"
	"strings"
)

const siteverify = "https://challenges.cloudflare.com/turnstile/v0/siteverify"

type Client struct {
	secret string
	url    string
	http   *http.Client
}

func New(secret string, httpClient *http.Client) *Client {
	return &Client{secret: secret, url: siteverify, http: httpClient}
}

func (c *Client) WithURL(u string) *Client {
	c.url = u
	return c
}

func (c *Client) Verify(ctx context.Context, token, remoteIP string) (bool, error) {
	if token == "" {
		return false, nil
	}
	form := url.Values{"secret": {c.secret}, "response": {token}}
	if remoteIP != "" {
		form.Set("remoteip", remoteIP)
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.url, strings.NewReader(form.Encode()))
	if err != nil {
		return false, fmt.Errorf("build siteverify: %w", err)
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := c.http.Do(req)
	if err != nil {
		return false, fmt.Errorf("siteverify: %w", err)
	}
	defer resp.Body.Close() //nolint:errcheck // response body close error is irrelevant
	if resp.StatusCode != http.StatusOK {
		return false, fmt.Errorf("siteverify: %d", resp.StatusCode)
	}
	var result struct {
		Success bool `json:"success"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&result); err != nil {
		return false, fmt.Errorf("decode siteverify: %w", err)
	}
	return result.Success, nil
}
