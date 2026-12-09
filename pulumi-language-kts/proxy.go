package main

import (
	"context"
	"errors"
	"io"

	rpc "github.com/pulumi/pulumi/sdk/v3/proto/go"
	"google.golang.org/grpc"
	"google.golang.org/grpc/metadata"
	"google.golang.org/protobuf/proto"
	"google.golang.org/protobuf/reflect/protoreflect"
	"google.golang.org/protobuf/types/dynamicpb"
	"google.golang.org/protobuf/types/known/structpb"
)

const runtimeService = "pulumirpc.LanguageRuntime"

func rewriteBinary(req proto.Message, jar string) proto.Message {
	m := req.ProtoReflect()
	field := m.Descriptor().Fields().ByName("info")
	if field == nil || field.Message() == nil ||
		field.Message().FullName() != (&rpc.ProgramInfo{}).ProtoReflect().Descriptor().FullName() || !m.Has(field) {
		return req
	}
	options := field.Message().Fields().ByName("options")
	fields := options.Message().Fields().ByName("fields")
	binary := protoreflect.ValueOfString("binary").MapKey()
	if m.Get(field).Message().Get(options).Message().Get(fields).Map().Has(binary) {
		return req
	}

	copy := proto.Clone(req)
	opts := copy.ProtoReflect().Mutable(field).Message().Mutable(options).Message()
	opts.Mutable(fields).Map().Set(binary, protoreflect.ValueOfMessage(structpb.NewStringValue(jar).ProtoReflect()))
	return copy
}

func upstreamContext(ctx context.Context) context.Context {
	md, _ := metadata.FromIncomingContext(ctx)
	delete(md, ":authority") // This hop has its own authority.
	return metadata.NewOutgoingContext(ctx, md)
}

// Register from the pinned protocol so every unary and server-streaming RPC is
// forwarded, even if the bundled Java host responds with Unimplemented.
func registerProxy(server *grpc.Server, conn *grpc.ClientConn, jar string) error {
	desc := grpc.ServiceDesc{ServiceName: runtimeService, HandlerType: (*interface{})(nil)}
	methods := rpc.File_pulumi_language_proto.Services().ByName("LanguageRuntime").Methods()
	for i := 0; i < methods.Len(); i++ {
		method := methods.Get(i)
		name := string(method.Name())
		fullName := "/" + runtimeService + "/" + name
		switch {
		case method.IsStreamingClient():
			return errors.New("unsupported client-streaming language RPC: " + fullName)
		case method.IsStreamingServer():
			stream := grpc.StreamDesc{StreamName: name, ServerStreams: true}
			stream.Handler = func(_ any, downstream grpc.ServerStream) error {
				req := dynamicpb.NewMessage(method.Input())
				if err := downstream.RecvMsg(req); err != nil {
					return err
				}
				ctx, cancel := context.WithCancel(upstreamContext(downstream.Context()))
				defer cancel()
				upstream, err := conn.NewStream(ctx, &grpc.StreamDesc{ServerStreams: true}, fullName)
				if err != nil {
					return err
				}
				if err := upstream.SendMsg(rewriteBinary(req, jar)); err != nil && !errors.Is(err, io.EOF) {
					return err
				}
				if err := upstream.CloseSend(); err != nil {
					return err
				}
				defer func() { downstream.SetTrailer(upstream.Trailer()) }()
				if headers, err := upstream.Header(); err == nil && len(headers) != 0 {
					if err := downstream.SendHeader(headers); err != nil {
						return err
					}
				}
				for {
					res := dynamicpb.NewMessage(method.Output())
					err := upstream.RecvMsg(res)
					if errors.Is(err, io.EOF) {
						return nil
					}
					if err != nil {
						return err
					}
					if err := downstream.SendMsg(res); err != nil {
						return err
					}
				}
			}
			desc.Streams = append(desc.Streams, stream)
		default:
			desc.Methods = append(desc.Methods, grpc.MethodDesc{
				MethodName: name,
				Handler: func(srv any, ctx context.Context, decode func(any) error, intercept grpc.UnaryServerInterceptor) (any, error) {
					req := dynamicpb.NewMessage(method.Input())
					if err := decode(req); err != nil {
						return nil, err
					}
					forward := func(ctx context.Context, req any) (any, error) {
						res := dynamicpb.NewMessage(method.Output())
						var headers, trailers metadata.MD
						err := conn.Invoke(upstreamContext(ctx), fullName, rewriteBinary(req.(proto.Message), jar), res,
							grpc.Header(&headers), grpc.Trailer(&trailers))
						if len(headers) != 0 {
							_ = grpc.SetHeader(ctx, headers)
						}
						if len(trailers) != 0 {
							_ = grpc.SetTrailer(ctx, trailers)
						}
						return res, err
					}
					if intercept != nil {
						return intercept(ctx, req, &grpc.UnaryServerInfo{Server: srv, FullMethod: fullName}, forward)
					}
					return forward(ctx, req)
				},
			})
		}
	}
	server.RegisterService(&desc, struct{}{})
	return nil
}
