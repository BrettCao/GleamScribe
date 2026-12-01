package service

import (
	"crypto/rand"
	"encoding/hex"
)

// A saved identicon seed fixes the avatar without storing duplicate images.
// It is public profile data, not an authentication credential.
func newAvatarSeed() string {
	var data [8]byte
	if _, err := rand.Read(data[:]); err != nil {
		panic(err)
	}
	return hex.EncodeToString(data[:])
}

func validAvatarSeed(seed string) bool {
	if len(seed) != 16 {
		return false
	}
	_, err := hex.DecodeString(seed)
	return err == nil
}
