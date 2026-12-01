package service

import (
	"context"
	"encoding/json"
	"strings"
	"testing"
)

func TestSimplePasswordPolicy(t *testing.T) {
	for _, value := range []string{"abc123", "a1b2c3", "ABC123", "abcd1!", strings.Repeat("a", 127) + "1"} {
		if !validPassword(value) {
			t.Fatal("simple password rejected")
		}
	}
	for _, value := range []string{"abc12", "abcdef", "123456", strings.Repeat("a", 128) + "1"} {
		if validPassword(value) {
			t.Fatal("invalid new password accepted")
		}
	}
	f := setup(t)
	name := "simple_" + randomToken(6)
	w := f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": name, "password": "abc123"}, nil)
	expect(t, w, 201)
	var tokens Tokens
	if err := json.Unmarshal(w.Body.Bytes(), &tokens); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _, _ = f.store.db.Exec("DELETE FROM users WHERE id=$1", tokens.User.ID) })
	expect(t, f.request("POST", "/api/v1/auth/password", tokens.AccessToken, map[string]string{"currentPassword": "abc123", "newPassword": "a1b2c3"}, nil), 204)
	expect(t, f.request("GET", "/api/v1/users/me", tokens.AccessToken, nil, nil), 401)
	expect(t, f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": name, "password": "a1b2c3"}, nil), 200)
}

func TestLegacyPasswordLoginStillWorks(t *testing.T) {
	f := setup(t)
	u := User{ID: randomToken(18), Username: "legacy_" + randomToken(6), PasswordHash: passwordHash("legacy-password"), AvatarSeed: newAvatarSeed()}
	_, session := f.s.newTokens(u.ID)
	if err := f.store.CreateAccount(context.Background(), u, session); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _, _ = f.store.db.Exec("DELETE FROM users WHERE id=$1", u.ID) })
	expect(t, f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": u.Username, "password": "legacy-password"}, nil), 200)
}
