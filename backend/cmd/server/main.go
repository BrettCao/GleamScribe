package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"shiguang/backend/internal/service"
)

func main() {
	if err := run(); err != nil {
		slog.Error("startup failed", "reason", err.Error())
		os.Exit(1)
	}
}
func run() error {
	settings, err := service.LoadSettings()
	if err != nil {
		return err
	}
	if strings.HasPrefix(settings.DatabaseURL, "sqlite:") {
		name := strings.TrimPrefix(settings.DatabaseURL, "sqlite:")
		if err = os.MkdirAll(filepath.Dir(name), 0700); err != nil {
			return err
		}
	}
	ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer cancel()
	initCtx, done := context.WithTimeout(ctx, 20*time.Second)
	store, err := service.OpenStore(initCtx, settings.DatabaseURL)
	done()
	if err != nil {
		return errors.New("database connection or migration failed")
	}
	defer store.Close()
	vault, err := service.NewVault(settings.EncryptionKey)
	if err != nil {
		return err
	}
	app := service.NewServer(store, vault, settings)
	server := &http.Server{Addr: settings.Address, Handler: app.Handler(), ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 15 * time.Second, WriteTimeout: 30 * time.Second, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 16 * 1024}
	failures := make(chan error, 1)
	go func() {
		slog.Info("server listening", "address", settings.Address, "mode", settings.Mode)
		failures <- server.ListenAndServe()
	}()
	ticker := time.NewTicker(time.Hour)
	defer ticker.Stop()
	audioTicker := time.NewTicker(5 * time.Minute)
	defer audioTicker.Stop()
	speechTicker := time.NewTicker(2 * time.Second)
	defer speechTicker.Stop()
	for {
		select {
		case <-speechTicker.C:
			if app.ProcessSpeechQueue(ctx) != nil {
				slog.Warn("speech queue will retry")
			}
		case <-audioTicker.C:
			cleanCtx, done := context.WithTimeout(ctx, 2*time.Minute)
			if app.CleanupSpeechUploads(cleanCtx) != nil {
				slog.Warn("temporary audio cleanup will retry")
			}
			done()
		case err := <-failures:
			if errors.Is(err, http.ErrServerClosed) {
				return nil
			}
			return err
		case <-ticker.C:
			cleanCtx, done := context.WithTimeout(ctx, 15*time.Second)
			if store.Cleanup(cleanCtx, time.Now().Unix()) != nil {
				slog.Warn("expired state cleanup failed")
			}
			done()
		case <-ctx.Done():
			stop, done := context.WithTimeout(context.Background(), 10*time.Second)
			defer done()
			return server.Shutdown(stop)
		}
	}
}
