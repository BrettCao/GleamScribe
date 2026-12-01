package service

import "encoding/json"

type User struct {
	ID           string `json:"id"`
	Username     string `json:"username"`
	Gender       string `json:"gender"`
	Birthday     string `json:"birthday"`
	Region       string `json:"region"`
	AvatarSeed   string `json:"avatarSeed"`
	CreatedAt    int64  `json:"createdAt"`
	PasswordHash string `json:"-"`
}
type Session struct {
	ID, UserID, AccessHash, RefreshHash          string
	AccessExpiresAt, RefreshExpiresAt, CreatedAt int64
}
type Tokens struct {
	AccessToken  string `json:"accessToken"`
	RefreshToken string `json:"refreshToken"`
	TokenType    string `json:"tokenType"`
	ExpiresIn    int64  `json:"expiresIn"`
	User         User   `json:"user"`
}
type ConfigDocument struct {
	Revision  int64           `json:"revision"`
	UpdatedAt int64           `json:"updatedAt"`
	Data      json.RawMessage `json:"data"`
}
type Task struct {
	ID                                        string          `json:"id"`
	UserID                                    string          `json:"-"`
	AgentID                                   string          `json:"agentId"`
	ClientReference                           string          `json:"clientReference"`
	Status                                    string          `json:"status"`
	CreatedAt                                 int64           `json:"createdAt"`
	UpdatedAt                                 int64           `json:"updatedAt"`
	Result                                    json.RawMessage `json:"result,omitempty"`
	Failure                                   string          `json:"failure,omitempty"`
	InputCipher, ResultCipher, CallbackCipher []byte          `json:"-"`
}
type TaskEvent struct {
	Status  string          `json:"status"`
	Result  json.RawMessage `json:"result,omitempty"`
	Failure string          `json:"failure,omitempty"`
}
type OAuthFlow struct {
	ID, StateHash, UserID, Provider, AgentID, Status string
	VerifierCipher                                   []byte
	ExpiresAt, CreatedAt                             int64
}
type Connection struct {
	ID          string `json:"id"`
	Provider    string `json:"provider"`
	AgentID     string `json:"agentId"`
	ExpiresAt   int64  `json:"expiresAt"`
	UpdatedAt   int64  `json:"updatedAt"`
	UserID      string `json:"-"`
	TokenCipher []byte `json:"-"`
}
type Provider struct {
	ClientID        string   `json:"clientId"`
	ClientSecret    string   `json:"clientSecret"`
	AuthorizeURL    string   `json:"authorizeUrl"`
	TokenURL        string   `json:"tokenUrl"`
	Scopes          []string `json:"scopes"`
	TokenAuthMethod string   `json:"tokenAuthMethod"`
}
