package main

import (
	"context"
	"errors"
	"io"
	"net"
	"testing"
	"time"

	rpc "github.com/pulumi/pulumi/sdk/v3/proto/go"
	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/credentials/insecure"
	"google.golang.org/grpc/metadata"
	"google.golang.org/grpc/status"
	"google.golang.org/protobuf/proto"
	"google.golang.org/protobuf/reflect/protoreflect"
	"google.golang.org/protobuf/types/dynamicpb"
	"google.golang.org/protobuf/types/known/structpb"
)

const testJar = "/installed plugin/app-all.jar"

func TestRewriteBinary(t *testing.T) {
	for _, tc := range []struct {
		name string
		opts *structpb.Struct
	}{
		{"nil options", nil},
		{"other options", &structpb.Struct{Fields: map[string]*structpb.Value{"flag": structpb.NewBoolValue(true)}}},
		{"explicit path", &structpb.Struct{Fields: map[string]*structpb.Value{"binary": structpb.NewStringValue("custom.jar")}}},
		{"explicit empty", &structpb.Struct{Fields: map[string]*structpb.Value{"binary": structpb.NewStringValue("")}}},
		{"explicit null", &structpb.Struct{Fields: map[string]*structpb.Value{"binary": structpb.NewNullValue()}}},
	} {
		t.Run(tc.name, func(t *testing.T) {
			req := &rpc.RunRequest{
				Project: "project", Stack: "dev", Pwd: "/work", Args: []string{"arg"}, DryRun: true,
				Config: map[string]string{"config": "value"}, MonitorAddress: "monitor",
				Info: &rpc.ProgramInfo{RootDirectory: "/work", ProgramDirectory: "/work/sub",
					EntryPoint: "code.pulumi.kts", Options: tc.opts},
			}
			before := proto.Clone(req)
			want := proto.CloneOf(req)
			if want.Info.Options == nil {
				want.Info.Options = &structpb.Struct{Fields: map[string]*structpb.Value{}}
			}
			if _, ok := want.Info.Options.Fields["binary"]; !ok {
				want.Info.Options.Fields["binary"] = structpb.NewStringValue(testJar)
			}
			if got := rewriteBinary(req, testJar); !proto.Equal(got, want) || !proto.Equal(req, before) {
				t.Fatalf("rewritten: %v; want: %v; original: %v", got, want, req)
			}
		})
	}
	req := &rpc.RunRequest{Project: "legacy"}
	if got := rewriteBinary(req, testJar); !proto.Equal(got, req) {
		t.Fatalf("nil program info was changed: %v", got)
	}
}

func dialTestServer(t *testing.T, server *grpc.Server) *grpc.ClientConn {
	t.Helper()
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(server.Stop)
	go func() { _ = server.Serve(listener) }()
	conn, err := grpc.NewClient(listener.Addr().String(), grpc.WithTransportCredentials(insecure.NewCredentials()))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = conn.Close() })
	return conn
}

func TestProxyForwardsProtocol(t *testing.T) {
	methods := rpc.File_pulumi_language_proto.Services().ByName("LanguageRuntime").Methods()
	type observed struct {
		method string
		req    proto.Message
		md     metadata.MD
	}
	seen := make(chan observed, 1)
	upstream := grpc.NewServer(grpc.UnknownServiceHandler(func(_ any, stream grpc.ServerStream) error {
		full, _ := grpc.MethodFromServerStream(stream)
		name := full[len("/"+runtimeService+"/"):]
		method := methods.ByName(protoreflect.Name(name))
		req := dynamicpb.NewMessage(method.Input())
		if err := stream.RecvMsg(req); err != nil {
			return err
		}
		md, _ := metadata.FromIncomingContext(stream.Context())
		seen <- observed{name, req, md}
		if err := stream.SetHeader(metadata.Pairs("test-header", "yes")); err != nil {
			return err
		}
		stream.SetTrailer(metadata.Pairs("test-trailer", "yes"))
		if name == "Template" {
			return status.Error(codes.Unimplemented, "from upstream")
		}
		res := dynamicpb.NewMessage(method.Output())
		res.SetUnknown([]byte{0xa0, 0x06, 0x2a})
		if err := stream.SendMsg(res); err != nil || !method.IsStreamingServer() {
			return err
		}
		return stream.SendMsg(res)
	}))
	proxy := grpc.NewServer()
	if err := registerProxy(proxy, dialTestServer(t, upstream), testJar); err != nil {
		t.Fatal(err)
	}
	conn := dialTestServer(t, proxy)

	withInfo := map[string]bool{
		"About": true, "GetProgramDependencies": true, "GetRequiredPlugins": true,
		"GetRequiredPackages": true, "Run": true, "InstallDependencies": true,
		"RuntimeOptionsPrompts": true, "Template": true, "RunPlugin": true, "Link": true,
	}
	if methods.Len() != 17 {
		t.Fatalf("review language protocol changes: found %d methods", methods.Len())
	}
	for i := 0; i < methods.Len(); i++ {
		method := methods.Get(i)
		name := string(method.Name())
		t.Run(name, func(t *testing.T) {
			ctx, cancel := context.WithTimeout(t.Context(), 5*time.Second)
			defer cancel()
			ctx = metadata.AppendToOutgoingContext(ctx, "test-request", name)
			full := "/" + runtimeService + "/" + name
			req := dynamicpb.NewMessage(method.Input())
			req.SetUnknown([]byte{0xa0, 0x06, 0x13})
			field := method.Input().Fields().ByName("info")
			if (field != nil) != withInfo[name] {
				t.Fatal("review ProgramInfo coverage")
			}
			want := proto.CloneOf(req)
			if field != nil {
				info := &rpc.ProgramInfo{RootDirectory: "/root", ProgramDirectory: "/root/sub", EntryPoint: "main.pulumi.kts"}
				req.Set(field, protoreflect.ValueOfMessage(info.ProtoReflect()))
				copy := proto.CloneOf(info)
				copy.Options = &structpb.Struct{Fields: map[string]*structpb.Value{"binary": structpb.NewStringValue(testJar)}}
				want.Set(field, protoreflect.ValueOfMessage(copy.ProtoReflect()))
			}
			assertResponse := func(res *dynamicpb.Message) {
				t.Helper()
				if string(res.GetUnknown()) != "\xa0\x06\x2a" {
					t.Fatalf("response was not preserved: %v", res)
				}
			}
			var headers, trailers metadata.MD
			if method.IsStreamingServer() {
				stream, err := conn.NewStream(ctx, &grpc.StreamDesc{ServerStreams: true}, full)
				if err != nil {
					t.Fatal(err)
				}
				if err := stream.SendMsg(req); err != nil {
					t.Fatal(err)
				}
				if err := stream.CloseSend(); err != nil {
					t.Fatal(err)
				}
				for j := 0; j < 2; j++ {
					res := dynamicpb.NewMessage(method.Output())
					if err := stream.RecvMsg(res); err != nil {
						t.Fatal(err)
					}
					assertResponse(res)
				}
				if err := stream.RecvMsg(dynamicpb.NewMessage(method.Output())); !errors.Is(err, io.EOF) {
					t.Fatalf("expected EOF, got %v", err)
				}
				headers, _ = stream.Header()
				trailers = stream.Trailer()
			} else {
				res := dynamicpb.NewMessage(method.Output())
				err := conn.Invoke(ctx, full, req, res, grpc.Header(&headers), grpc.Trailer(&trailers))
				if name == "Template" {
					if s := status.Convert(err); s.Code() != codes.Unimplemented || s.Message() != "from upstream" {
						t.Fatalf("unexpected forwarded error: %v", err)
					}
				} else {
					if err != nil {
						t.Fatal(err)
					}
					assertResponse(res)
				}
			}
			select {
			case got := <-seen:
				if got.method != name || !proto.Equal(got.req, want) || len(got.md.Get("test-request")) != 1 {
					t.Fatalf("wrong upstream call: %+v; want %s %v", got, name, want)
				}
			case <-ctx.Done():
				t.Fatal("upstream did not receive the call")
			}
			if len(headers.Get("test-header")) != 1 || len(trailers.Get("test-trailer")) != 1 {
				t.Fatalf("metadata lost: headers=%v trailers=%v", headers, trailers)
			}
		})
	}
}

func TestProxyPropagatesCancellation(t *testing.T) {
	ready, stopped := make(chan struct{}), make(chan struct{})
	upstream := grpc.NewServer(grpc.UnknownServiceHandler(func(_ any, s grpc.ServerStream) error {
		if err := s.RecvMsg(&rpc.InstallDependenciesRequest{}); err != nil {
			return err
		}
		close(ready)
		<-s.Context().Done()
		close(stopped)
		return s.Context().Err()
	}))
	proxy := grpc.NewServer()
	if err := registerProxy(proxy, dialTestServer(t, upstream), testJar); err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithTimeout(t.Context(), 5*time.Second)
	defer cancel()
	client := rpc.NewLanguageRuntimeClient(dialTestServer(t, proxy))
	stream, err := client.InstallDependencies(ctx, &rpc.InstallDependenciesRequest{Info: &rpc.ProgramInfo{}})
	if err != nil {
		t.Fatal(err)
	}
	select {
	case <-ready:
	case <-ctx.Done():
		t.Fatal("stream never reached upstream")
	}
	cancel()
	if _, err := stream.Recv(); status.Code(err) != codes.Canceled {
		t.Fatalf("expected canceled stream: %v", err)
	}
	select {
	case <-stopped:
	case <-time.After(5 * time.Second):
		t.Fatal("upstream stream not canceled")
	}
}
