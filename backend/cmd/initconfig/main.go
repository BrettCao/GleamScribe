package main

import (
	"crypto/rand"
	"encoding/base64"
	"fmt"
	"os"
)

func main() {
	key := make([]byte, 32)
	if _, e := rand.Read(key); e != nil {
		panic(e)
	}
	dbKey := make([]byte, 24)
	if _, e := rand.Read(dbKey); e != nil {
		panic(e)
	}
	content := "APP_MODE=development\nHTTP_ADDR=127.0.0.1:8080\nPUBLIC_BASE_URL=http://127.0.0.1:8080\nDATABASE_URL=sqlite:data/shiguang.db\nDATA_ENCRYPTION_KEY=" + base64.StdEncoding.EncodeToString(key) + "\nPOSTGRES_PASSWORD=" + base64.RawURLEncoding.EncodeToString(dbKey) + "\nOAUTH_PROVIDERS_JSON={}\n"
	f, e := os.OpenFile(".env", os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0600)
	if e != nil {
		fmt.Fprintln(os.Stderr, "Cannot create .env; existing configuration is never overwritten.")
		os.Exit(1)
	}
	if _, e = f.WriteString(content); e != nil {
		f.Close()
		os.Exit(1)
	}
	if e = f.Close(); e != nil {
		os.Exit(1)
	}
	fmt.Println("Created local .env with a persistent encryption key. Keep it private and backed up.")
}
