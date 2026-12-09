package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"runtime"
	"syscall"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/health"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
)

const maxRPCSize = 400 * 1024 * 1024 // Match Pulumi's language-host channel.

func distribution(executable string) (host, jar string, err error) {
	path, err := filepath.Abs(executable)
	if err != nil {
		return "", "", err
	}
	path, err = filepath.EvalSymlinks(path)
	if err != nil {
		return "", "", fmt.Errorf("resolve plugin executable: %w", err)
	}
	dir := filepath.Dir(path)
	exeExt := ""
	if runtime.GOOS == "windows" {
		exeExt = ".exe"
	}
	host = filepath.Join(dir, "pulumi-language-java"+exeExt)
	jar = filepath.Join(dir, "app-all.jar")
	for _, asset := range []string{host, jar} {
		info, err := os.Stat(asset)
		if err != nil {
			return "", "", fmt.Errorf("locate bundled asset (reinstall the full kts archive): %w", err)
		}
		if !info.Mode().IsRegular() ||
			(runtime.GOOS != "windows" && asset == host && info.Mode()&0111 == 0) {
			return "", "", fmt.Errorf("invalid bundled asset %q; reinstall the full kts archive", asset)
		}
	}
	return host, jar, nil
}

func serve(ctx context.Context, child *javaHost, jar string, stdout io.Writer) error {
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		return err
	}
	defer listener.Close()
	server := grpc.NewServer(grpc.MaxRecvMsgSize(maxRPCSize))
	defer server.Stop()
	if err := registerProxy(server, child.conn, jar); err != nil {
		return err
	}
	healthService := health.NewServer()
	healthService.SetServingStatus(runtimeService, healthpb.HealthCheckResponse_SERVING)
	healthpb.RegisterHealthServer(server, healthService)

	done := make(chan error, 1)
	go func() { done <- server.Serve(listener) }()
	if _, err := fmt.Fprintln(stdout, listener.Addr().(*net.TCPAddr).Port); err != nil {
		return fmt.Errorf("announce language host port: %w", err)
	}
	select {
	case <-ctx.Done():
		return nil
	case <-child.done:
		if ctx.Err() != nil {
			return nil
		}
		return child.exitError()
	case err := <-done:
		return err
	}
}

func run(ctx context.Context, args []string) error {
	flags := flag.NewFlagSet("pulumi-language-kts", flag.ContinueOnError)
	tracing := flags.String("tracing", "", "Pulumi tracing endpoint")
	flags.Bool("logtostderr", false, "accepted for Pulumi --logflow; diagnostics always go to stderr")
	flags.Int("v", 0, "accepted for Pulumi --logflow")
	if err := flags.Parse(args); err != nil {
		return err
	}
	if flags.NArg() != 1 || flags.Arg(0) == "" {
		return errors.New("expected the Pulumi engine address")
	}
	if runtime.GOOS != "darwin" && runtime.GOOS != "linux" && runtime.GOOS != "windows" {
		return fmt.Errorf("kts distributions do not support %s", runtime.GOOS)
	}
	executable, err := os.Executable()
	if err != nil {
		return err
	}
	host, jar, err := distribution(executable)
	if err != nil {
		return err
	}
	if _, err := exec.LookPath("java"); err != nil {
		return fmt.Errorf("Java is required by the bundled Kotlin runtime; put a compatible java on PATH: %w", err)
	}
	var childArgs []string
	if *tracing != "" {
		childArgs = append(childArgs, "--tracing", *tracing)
	}
	childArgs = append(childArgs, flags.Arg(0))
	startup, cancel := context.WithTimeout(ctx, 15*time.Second)
	child, err := startJava(startup, host, childArgs, os.Stderr)
	cancel()
	if err != nil {
		return err
	}
	defer child.close()
	return serve(ctx, child, jar, os.Stdout)
}

func main() {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	// Pulumi keeps the plugin stdin pipe open. EOF also catches loss of the
	// CLI when it cannot deliver a shutdown signal (e.g. a crash).
	if info, err := os.Stdin.Stat(); err == nil && info.Mode()&os.ModeNamedPipe != 0 {
		go func() {
			_, _ = io.Copy(io.Discard, os.Stdin)
			cancel()
		}()
	}
	if err := run(ctx, os.Args[1:]); err != nil && !errors.Is(err, flag.ErrHelp) && ctx.Err() == nil {
		fmt.Fprintln(os.Stderr, "pulumi-language-kts:", err)
		os.Exit(1)
	}
}
