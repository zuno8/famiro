package handler

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"regexp"
	"strings"

	"github.com/zuno8/famiro/api/internal/model"
	"github.com/zuno8/famiro/api/internal/service"
)

const bodyLimit = 16 << 10

var (
	homePattern    = regexp.MustCompile(`^[A-Za-z0-9_-]{43}$`)
	sessionPattern = regexp.MustCompile(`^cs_[A-Za-z0-9_]+$`)
	locales        = map[string]bool{"ja": true, "en": true}
)

type Verifier interface {
	Verify(ctx context.Context, idToken string) (model.Account, error)
}

type Licenses interface {
	Checkout(ctx context.Context, acct model.Account, home string, platforms model.Platforms, locale string) (string, string, error)
	License(ctx context.Context, acct model.Account, home, session string, move bool) (string, error)
}

type Relay interface {
	RegisterHub(ctx context.Context, acct model.Account, home, turnstile, remoteIP string) error
	Grant(ctx context.Context, acct model.Account) (string, error)
	Pair(ctx context.Context, r service.PairRequest) (string, error)
	PublishOffer(ctx context.Context, acct model.Account, id, sealed string) error
	Offer(ctx context.Context, id, turnstile, remoteIP string) (string, error)
	Revoke(ctx context.Context, acct model.Account, homeID, client string) error
}

type api struct {
	verifier Verifier
	licenses Licenses
	relay    Relay
}

type signedIn func(w http.ResponseWriter, r *http.Request, acct model.Account) error

type open func(w http.ResponseWriter, r *http.Request) error

func New(verifier Verifier, licenses Licenses, relay Relay) http.Handler {
	a := &api{verifier: verifier, licenses: licenses, relay: relay}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/done", page(done))
	mux.HandleFunc("GET /api/cancel", page(cancelled))
	mux.Handle("POST /api/checkout", a.signedIn(a.checkout))
	mux.Handle("POST /api/license", a.signedIn(a.license))
	mux.Handle("POST /api/hub", a.signedIn(a.hub))
	mux.Handle("POST /api/grant", a.signedIn(a.grant))
	mux.Handle("POST /api/offer/publish", a.signedIn(a.publish))
	mux.Handle("POST /api/revoke", a.signedIn(a.revoke))
	mux.Handle("POST /api/token", a.open(a.token))
	mux.Handle("POST /api/offer", a.open(a.offer))
	mux.HandleFunc("/", func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "not_found"})
	})
	return recovered(mux)
}

func (a *api) checkout(w http.ResponseWriter, r *http.Request, acct model.Account) error {
	var body struct {
		Home      string `json:"home"`
		Platforms *struct {
			IOS     *int `json:"ios"`
			Android *int `json:"android"`
			Other   *int `json:"other"`
		} `json:"platforms"`
		Locale *string `json:"locale"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	if !homePattern.MatchString(body.Home) || body.Platforms == nil {
		return model.ErrBadRequest
	}
	counts := []*int{body.Platforms.IOS, body.Platforms.Android, body.Platforms.Other}
	for _, c := range counts {
		if c == nil || *c < 0 {
			return model.ErrBadRequest
		}
	}
	locale := "auto"
	if body.Locale != nil {
		if !locales[*body.Locale] {
			return model.ErrBadRequest
		}
		locale = *body.Locale
	}
	platforms := model.Platforms{IOS: *body.Platforms.IOS, Android: *body.Platforms.Android, Other: *body.Platforms.Other}
	url, session, err := a.licenses.Checkout(r.Context(), acct, body.Home, platforms, locale)
	if err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{"url": url, "session": session})
	return nil
}

func (a *api) license(w http.ResponseWriter, r *http.Request, acct model.Account) error {
	var body struct {
		Home    string  `json:"home"`
		Session *string `json:"session"`
		Move    any     `json:"move"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	session := ""
	if body.Session != nil {
		if !sessionPattern.MatchString(*body.Session) {
			return model.ErrBadRequest
		}
		session = *body.Session
	}
	if !homePattern.MatchString(body.Home) {
		return model.ErrBadRequest
	}
	token, err := a.licenses.License(r.Context(), acct, body.Home, session, body.Move == true)
	if err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{"license": token})
	return nil
}

func (a *api) hub(w http.ResponseWriter, r *http.Request, acct model.Account) error {
	var body struct {
		Home      string `json:"home"`
		Turnstile string `json:"turnstile"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	if !homePattern.MatchString(body.Home) {
		return model.ErrBadRequest
	}
	if err := a.relay.RegisterHub(r.Context(), acct, body.Home, body.Turnstile, remoteIP(r)); err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{})
	return nil
}

func (a *api) grant(w http.ResponseWriter, r *http.Request, acct model.Account) error {
	pass, err := a.relay.Grant(r.Context(), acct)
	if err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{"pass": pass})
	return nil
}

func (a *api) publish(w http.ResponseWriter, r *http.Request, acct model.Account) error {
	var body struct {
		ID     string `json:"id"`
		Sealed string `json:"sealed"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	if err := a.relay.PublishOffer(r.Context(), acct, body.ID, body.Sealed); err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{})
	return nil
}

func (a *api) revoke(w http.ResponseWriter, r *http.Request, acct model.Account) error {
	var body struct {
		Home   string `json:"home"`
		Client string `json:"client"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	if err := a.relay.Revoke(r.Context(), acct, body.Home, body.Client); err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{})
	return nil
}

func (a *api) token(w http.ResponseWriter, r *http.Request) error {
	var body struct {
		Pass     string `json:"pass"`
		Home     string `json:"home"`
		Request  string `json:"request"`
		Platform string `json:"platform"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	token, err := a.relay.Pair(r.Context(), service.PairRequest{Pass: body.Pass, HomeID: body.Home, Request: body.Request, Platform: body.Platform})
	if err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{"token": token})
	return nil
}

func (a *api) offer(w http.ResponseWriter, r *http.Request) error {
	var body struct {
		ID        string `json:"id"`
		Turnstile string `json:"turnstile"`
	}
	if err := decode(r, &body); err != nil {
		return err
	}
	sealed, err := a.relay.Offer(r.Context(), body.ID, body.Turnstile, remoteIP(r))
	if err != nil {
		return err
	}
	writeJSON(w, http.StatusOK, map[string]string{"sealed": sealed})
	return nil
}

func (a *api) signedIn(next signedIn) http.Handler {
	return a.open(func(w http.ResponseWriter, r *http.Request) error {
		token, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
		if !ok || token == "" {
			return model.ErrUnauthorized
		}
		acct, err := a.verifier.Verify(r.Context(), token)
		if err != nil {
			slog.InfoContext(r.Context(), "token refused", "error", err)
			return model.ErrUnauthorized
		}
		return next(w, r, acct)
	})
}

func (a *api) open(next open) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		r.Body = http.MaxBytesReader(w, r.Body, bodyLimit)
		err := next(w, r)
		if err == nil {
			return
		}
		var refusal *model.Error
		switch {
		case errors.As(err, &refusal):
			body := map[string]any{"error": refusal.Code}
			for k, v := range refusal.Extra {
				body[k] = v
			}
			writeJSON(w, refusal.Status, body)
		case errors.Is(err, model.ErrUpstream):
			slog.ErrorContext(r.Context(), "upstream failed", "path", r.URL.Path, "error", err)
			writeJSON(w, http.StatusBadGateway, map[string]string{"error": "upstream"})
		default:
			slog.ErrorContext(r.Context(), "request failed", "path", r.URL.Path, "error", err)
			writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "internal"})
		}
	})
}

func decode(r *http.Request, v any) error {
	defer r.Body.Close() //nolint:errcheck // request body close error is irrelevant
	if err := json.NewDecoder(r.Body).Decode(v); err != nil {
		return model.ErrBadRequest
	}
	return nil
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(v); err != nil {
		slog.Error("encode response", "error", err)
	}
}

func remoteIP(r *http.Request) string {
	forwarded, _, _ := strings.Cut(r.Header.Get("X-Forwarded-For"), ",")
	return strings.TrimSpace(forwarded)
}

func recovered(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		defer func() {
			if v := recover(); v != nil {
				slog.ErrorContext(r.Context(), "panic", "path", r.URL.Path, "panic", v)
				writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "internal"})
			}
		}()
		next.ServeHTTP(w, r)
	})
}
