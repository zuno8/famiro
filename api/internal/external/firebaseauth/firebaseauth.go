// Package firebaseauth verifies ID tokens and manages the custom claims and tokens that open the relay. Minting signs
// with the runtime service account through the IAM signBlob API, so that account needs
// roles/iam.serviceAccountTokenCreator on itself.
package firebaseauth

import (
	"context"
	"fmt"

	firebase "firebase.google.com/go/v4"
	"firebase.google.com/go/v4/auth"

	"github.com/zuno8/famiro/api/internal/model"
)

type Client struct {
	auth *auth.Client
}

func New(ctx context.Context, projectID string) (*Client, error) {
	app, err := firebase.NewApp(ctx, &firebase.Config{ProjectID: projectID})
	if err != nil {
		return nil, fmt.Errorf("init firebase app: %w", err)
	}
	client, err := app.Auth(ctx)
	if err != nil {
		return nil, fmt.Errorf("init firebase auth: %w", err)
	}
	return &Client{auth: client}, nil
}

// Verify returns the caller; an anonymous token is refused.
func (c *Client) Verify(ctx context.Context, idToken string) (model.Account, error) {
	token, err := c.auth.VerifyIDToken(ctx, idToken)
	if err != nil {
		return model.Account{}, fmt.Errorf("verify id token: %w", err)
	}
	if token.Firebase.SignInProvider == "anonymous" {
		return model.Account{}, fmt.Errorf("anonymous token")
	}
	acct := model.Account{UID: token.UID}
	acct.Email, _ = token.Claims["email"].(string)
	acct.Verified, _ = token.Claims["email_verified"].(bool)
	acct.Home, _ = token.Claims["home"].(string)
	acct.Client, _ = token.Claims["client"].(string)
	if clients, ok := token.Claims["clients"].([]any); ok {
		for _, c := range clients {
			if id, ok := c.(string); ok {
				acct.Clients = append(acct.Clients, id)
			}
		}
	}
	return acct, nil
}

func (c *Client) SetClaims(ctx context.Context, uid string, claims map[string]any) error {
	if err := c.auth.SetCustomUserClaims(ctx, uid, claims); err != nil {
		return fmt.Errorf("set claims: %w", err)
	}
	return nil
}

func (c *Client) CustomToken(ctx context.Context, uid string, claims map[string]any) (string, error) {
	token, err := c.auth.CustomTokenWithClaims(ctx, uid, claims)
	if err != nil {
		return "", fmt.Errorf("mint custom token: %w", err)
	}
	return token, nil
}

// SignOut cancels the user's sign-ins; an unknown user is already signed out.
func (c *Client) SignOut(ctx context.Context, uid string) error {
	if err := c.auth.RevokeRefreshTokens(ctx, uid); err != nil && !auth.IsUserNotFound(err) {
		return fmt.Errorf("revoke refresh tokens: %w", err)
	}
	return nil
}
