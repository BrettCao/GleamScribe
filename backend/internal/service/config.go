package service

import (
	"encoding/base64"
	"encoding/json"
	"fmt"
	"net/url"
	"os"
	"regexp"
	"strings"
)

type Settings struct {
	Address, DatabaseURL, PublicURL, Mode              string
	COSURL, COSSecretID, COSSecretKey, COSSessionToken string
	VolcASRKey                                         string
	EncryptionKey                                      []byte
	Providers                                          map[string]Provider
}

var cosBucketHost = regexp.MustCompile(`^[a-z0-9-]+-[0-9]+\.cos\.[a-z0-9-]+\.myqcloud\.com$`)

func env(name, fallback string) string {
	v := os.Getenv(name)
	if v == "" {
		return fallback
	}
	return v
}
func LoadSettings() (Settings, error) {
	s := Settings{Address: env("HTTP_ADDR", "127.0.0.1:8080"), DatabaseURL: env("DATABASE_URL", "sqlite:data/shiguang.db"), PublicURL: strings.TrimRight(env("PUBLIC_BASE_URL", "http://127.0.0.1:8080"), "/"), Mode: env("APP_MODE", "development"), Providers: map[string]Provider{}}
	s.VolcASRKey = os.Getenv("VOLC_ASR_API_KEY")
	s.COSURL = env("COS_BUCKET_URL", "")
	s.COSSecretID = os.Getenv("COS_SECRET_ID")
	s.COSSecretKey = os.Getenv("COS_SECRET_KEY")
	s.COSSessionToken = os.Getenv("COS_SESSION_TOKEN")
	if s.COSURL != "" {
		u, e := url.Parse(s.COSURL)
		if e != nil || u.Scheme != "https" || u.User != nil || u.ForceQuery || u.RawQuery != "" || u.Fragment != "" || u.Path != "" || !cosBucketHost.MatchString(u.Host) {
			return s, fmt.Errorf("invalid COS_BUCKET_URL")
		}
	}
	if s.Mode != "development" && s.Mode != "production" {
		return s, fmt.Errorf("APP_MODE must be development or production")
	}
	var e error
	s.EncryptionKey, e = base64.StdEncoding.DecodeString(os.Getenv("DATA_ENCRYPTION_KEY"))
	if e != nil || len(s.EncryptionKey) != 32 {
		return s, fmt.Errorf("set DATA_ENCRYPTION_KEY to a base64-encoded 32-byte persistent key")
	}
	public, _ := url.Parse(s.PublicURL)
	allowHTTP := s.Mode == "development" && (env("ALLOW_INSECURE_HTTP", "false") == "true" || public != nil && (public.Hostname() == "localhost" || public.Hostname() == "127.0.0.1" || public.Hostname() == "::1"))
	if e = validateURL(s.PublicURL, allowHTTP); e != nil {
		return s, fmt.Errorf("PUBLIC_BASE_URL: %w", e)
	}
	if s.Mode == "production" && strings.HasPrefix(s.DatabaseURL, "sqlite:") {
		return s, fmt.Errorf("production requires PostgreSQL DATABASE_URL")
	}
	if raw := os.Getenv("OAUTH_PROVIDERS_JSON"); raw != "" {
		if e = json.Unmarshal([]byte(raw), &s.Providers); e != nil {
			return s, fmt.Errorf("invalid OAUTH_PROVIDERS_JSON")
		}
	}
	for name, p := range s.Providers {
		if !regexp.MustCompile(`^[a-z][a-z0-9_-]{0,31}$`).MatchString(name) || p.ClientID == "" {
			return s, fmt.Errorf("invalid OAuth provider registration")
		}
		if name == "claude" {
			return s, fmt.Errorf("official Claude is disabled")
		}
		if validateURL(p.AuthorizeURL, false) != nil || validateURL(p.TokenURL, false) != nil {
			return s, fmt.Errorf("OAuth provider endpoints must use HTTPS")
		}
		if p.TokenAuthMethod != "" && p.TokenAuthMethod != "none" && p.TokenAuthMethod != "client_secret_post" && p.TokenAuthMethod != "client_secret_basic" {
			return s, fmt.Errorf("invalid tokenAuthMethod")
		}
	}
	return s, nil
}
func validateURL(raw string, local bool) error {
	u, e := url.Parse(raw)
	if e != nil || u.Host == "" || u.User != nil || u.RawQuery != "" || u.Fragment != "" {
		return fmt.Errorf("invalid URL")
	}
	if u.Scheme == "https" {
		return nil
	}
	if local && u.Scheme == "http" {
		return nil
	}
	return fmt.Errorf("HTTPS required")
}
