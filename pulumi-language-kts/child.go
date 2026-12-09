package main

import (
	"bufio"
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"os/exec"
	"strconv"
	"strings"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/credentials/insecure"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
)

type javaHost struct {
	cmd     *exec.Cmd
	conn    *grpc.ClientConn
	output  *os.File
	done    chan struct{}
	waitErr error // Read only after done closes.
}

func startJava(ctx context.Context, host string, args []string, stderr *os.File) (*javaHost, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	// Own the pipe so Wait can reap the child without racing the port reader.
	out, writer, err := os.Pipe()
	if err != nil {
		return nil, err
	}
	cmd := exec.Command(host, args...)
	cmd.Stdout, cmd.Stderr = writer, stderr
	if err := cmd.Start(); err != nil {
		_ = writer.Close()
		_ = out.Close()
		return nil, fmt.Errorf("start bundled Java host %q: %w", host, err)
	}
	_ = writer.Close()
	child := &javaHost{cmd: cmd, output: out, done: make(chan struct{})}
	go func() {
		child.waitErr = cmd.Wait()
		close(child.done)
	}()
	ready, cancel := context.WithCancel(ctx)
	defer cancel()
	go func() {
		select {
		case <-child.done:
			cancel()
		case <-ready.Done():
		}
	}()

	port := make(chan string, 1)
	go func() {
		reader := bufio.NewReaderSize(out, 256)
		line, err := reader.ReadSlice('\n')
		if err != nil {
			if errors.Is(err, io.EOF) && len(line) == 0 {
				// The child usually exits when it closes stdout. Let Wait
				// capture the actual exit status rather than reporting a bad port.
				return
			}
			port <- string(line) + " (unterminated or oversized port line)"
			return
		}
		port <- string(line)
		_, _ = io.Copy(stderr, reader)
	}()
	if err := child.connect(ready, port); err != nil {
		select {
		case <-child.done:
			err = child.exitError()
		default:
		}
		child.close()
		return nil, fmt.Errorf("Java language host startup: %w", err)
	}
	return child, nil
}

func (h *javaHost) connect(ctx context.Context, port <-chan string) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case line := <-port:
		value := strings.TrimSpace(line)
		n, err := strconv.ParseUint(value, 10, 16)
		if err != nil || n == 0 {
			return fmt.Errorf("expected a port on stdout, got %q", value)
		}
		h.conn, err = grpc.NewClient(net.JoinHostPort("127.0.0.1", strconv.FormatUint(n, 10)),
			grpc.WithTransportCredentials(insecure.NewCredentials()),
			grpc.WithDefaultCallOptions(grpc.MaxCallRecvMsgSize(maxRPCSize)))
		if err != nil {
			return err
		}
		reply, err := healthpb.NewHealthClient(h.conn).Check(ctx, &healthpb.HealthCheckRequest{Service: runtimeService},
			grpc.WaitForReady(true))
		if err != nil {
			return fmt.Errorf("check Java language host on port %d: %w", n, err)
		}
		if reply.GetStatus() != healthpb.HealthCheckResponse_SERVING {
			return fmt.Errorf("Java language host health: %s", reply.GetStatus())
		}
		return nil
	}
}

func (h *javaHost) exitError() error {
	if h.waitErr != nil {
		return fmt.Errorf("bundled Java language host exited: %w", h.waitErr)
	}
	return errors.New("bundled Java language host exited unexpectedly")
}

func (h *javaHost) close() {
	if h.conn != nil {
		_ = h.conn.Close() // Cancel in-flight Java RPCs before stopping the host.
	}
	defer h.output.Close()
	select {
	case <-h.done:
		return
	default:
	}
	_ = h.cmd.Process.Signal(os.Interrupt)
	timer := time.NewTimer(2 * time.Second)
	defer timer.Stop()
	select {
	case <-h.done:
	case <-timer.C:
		_ = h.cmd.Process.Kill()
		<-h.done
	}
}
