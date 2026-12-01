package service

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestUnicodeUsernamePolicy(t *testing.T) {
	for _, name := range []string{"示例", "拾光随记", "示例User_01", "用户.名-01", "_我", strings.Repeat("光", 64), strings.Repeat("𠮷", 64)} {
		if !usernamePattern.MatchString(name) {
			t.Errorf("valid username rejected: %q", name)
		}
	}
	for _, name := range []string{"", "天", "用 户", ".用户", "-用户", "用户🙂", "用户\n", strings.Repeat("光", 65)} {
		if usernamePattern.MatchString(name) {
			t.Errorf("invalid username accepted: %q", name)
		}
	}
}

func TestChineseUsernameAccountRoundTrip(t *testing.T) {
	for _, name := range []string{"示例", "示例User_01", strings.Repeat("𠮷", 64)} {
		t.Run(name, func(t *testing.T) {
			f := setup(t)
			w := f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": " " + name + " ", "password": "abc123"}, nil)
			expect(t, w, 201)
			var registered Tokens
			if err := json.Unmarshal(w.Body.Bytes(), &registered); err != nil {
				t.Fatal(err)
			}
			if registered.User.Username != name {
				t.Fatal("username was not preserved")
			}
			t.Cleanup(func() { _, _ = f.store.db.Exec("DELETE FROM users WHERE id=$1", registered.User.ID) })
			login := strings.ToLower(name)
			expect(t, f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": login, "password": "abc123"}, nil), 409)
			w = f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": " " + login + " ", "password": "abc123"}, nil)
			expect(t, w, 200)
			var loggedIn Tokens
			if err := json.Unmarshal(w.Body.Bytes(), &loggedIn); err != nil {
				t.Fatal(err)
			}
			if loggedIn.User.ID != registered.User.ID || loggedIn.User.Username != name {
				t.Fatal("login did not return the same Chinese username")
			}
			expect(t, f.request("GET", "/api/v1/users/me", loggedIn.AccessToken, nil, nil), 200)
			expect(t, f.request("DELETE", "/api/v1/users/me", loggedIn.AccessToken, map[string]string{"password": "abc123"}, nil), 204)
		})
	}
}
