package main

import (
	"bytes"
	"context"
	"fmt"
	"net"
	"os"
	"os/signal"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/health"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
)

func TestDistributionResolvesInstalledAssets(t *testing.T) {
	installed, project := t.TempDir(), t.TempDir()
	exeExt := ""
	if runtime.GOOS == "windows" {
		exeExt = ".exe"
	}
	plugin := filepath.Join(installed, "pulumi-language-kts"+exeExt)
	host := filepath.Join(installed, "pulumi-language-java"+exeExt)
	jar := filepath.Join(installed, "app-all.jar")
	for _, path := range []string{plugin, host, jar} {
		if err := os.WriteFile(path, nil, 0700); err != nil {
			t.Fatal(err)
		}
	}
	executable := plugin
	if runtime.GOOS != "windows" {
		executable = filepath.Join(project, "pulumi-language-kts")
		if err := os.Symlink(plugin, executable); err != nil {
			t.Fatal(err)
		}
	}
	t.Chdir(project)
	if h, j, err := distribution(executable); err != nil || h != host || j != jar {
		// On macOS TempDir may contain a /var -> /private/var symlink.
		physical, resolveErr := filepath.EvalSymlinks(installed)
		if resolveErr != nil || err != nil || h != filepath.Join(physical, filepath.Base(host)) ||
			j != filepath.Join(physical, filepath.Base(jar)) {
			t.Fatalf("unexpected layout: %q %q %v", h, j, err)
		}
	}
	if err := os.Remove(jar); err != nil {
		t.Fatal(err)
	}
	if _, _, err := distribution(executable); err == nil || !strings.Contains(err.Error(), "app-all.jar") {
		t.Fatalf("expected missing jar diagnostic, got %v", err)
	}
}

func TestFakeJavaHost(t *testing.T) {
	if os.Getenv("KTS_TEST_CHILD") != "1" {
		return
	}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt)
	defer stop()
	switch os.Args[len(os.Args)-1] {
	case "bad-port":
		fmt.Println("not a port")
		<-ctx.Done()
	case "exit":
		os.Exit(7)
	case "hang":
		<-ctx.Done()
	default:
		listener, err := net.Listen("tcp4", "127.0.0.1:0")
		if err != nil {
			os.Exit(2)
		}
		server := grpc.NewServer()
		service := health.NewServer()
		service.SetServingStatus(runtimeService, healthpb.HealthCheckResponse_SERVING)
		healthpb.RegisterHealthServer(server, service)
		fmt.Println(listener.Addr().(*net.TCPAddr).Port)
		fmt.Println("post-port diagnostic")
		go func() { _ = server.Serve(listener) }()
		<-ctx.Done()
		server.Stop()
	}
}

func TestChildLifecycle(t *testing.T) {
	t.Setenv("KTS_TEST_CHILD", "1")
	executable, err := os.Executable()
	if err != nil {
		t.Fatal(err)
	}
	args := []string{"-test.run=^TestFakeJavaHost$", "--"}
	log, err := os.CreateTemp(t.TempDir(), "child-stderr-*")
	if err != nil {
		t.Fatal(err)
	}
	defer log.Close()

	t.Run("startup and shutdown", func(t *testing.T) {
		startup, cancelStartup := context.WithTimeout(t.Context(), 5*time.Second)
		child, err := startJava(startup, executable, append(args, "serve"), log)
		cancelStartup()
		if err != nil {
			t.Fatal(err)
		}
		defer child.close()

		ctx, cancel := context.WithCancel(t.Context())
		cancel()
		var stdout bytes.Buffer
		if err := serve(ctx, child, testJar, &stdout); err != nil {
			t.Fatal(err)
		}
		if port := stdout.String(); strings.Count(port, "\n") != 1 || strings.Contains(port, "diagnostic") {
			t.Fatalf("unexpected protocol stdout %q", port)
		}
		child.close()
		if child.waitErr != nil {
			t.Fatalf("expected graceful child shutdown, got %v", child.waitErr)
		}
	})
	for _, tc := range []struct {
		mode, want string
		timeout    time.Duration
	}{
		{"bad-port", "expected a port on stdout", 5 * time.Second},
		{"exit", "exit status 7", 5 * time.Second},
		{"hang", "deadline exceeded", 500 * time.Millisecond},
	} {
		t.Run(tc.mode, func(t *testing.T) {
			ctx, cancel := context.WithTimeout(t.Context(), tc.timeout)
			defer cancel()
			child, err := startJava(ctx, executable, append(args, tc.mode), log)
			if child != nil {
				child.close()
				t.Fatal("unexpected child startup success")
			}
			if err == nil || !strings.Contains(err.Error(), tc.want) {
				t.Fatalf("expected %q, got %v", tc.want, err)
			}
		})
	}
}
