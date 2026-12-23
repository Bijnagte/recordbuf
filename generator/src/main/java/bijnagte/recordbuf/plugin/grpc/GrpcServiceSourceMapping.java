package bijnagte.recordbuf.plugin.grpc;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.JavaKeywords;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Modifiers;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.core.GeneratedDocs;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Service;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Maps one proto {@code service} to its generated {@code <Service>Grpc} class: the method
 * descriptors, the server base class {@code <Service>ImplBase}, and the async and blocking client
 * stubs. The shape follows protoc-gen-grpc-java, with recordbuf records as the messages.
 *
 * <p>Everything is built from grpc-java's public types and the {@code :recordbuf-grpc} runtime, so
 * interceptors, call options and server reflection work as they do for protoc-gen-grpc-java's
 * classes. Each rpc becomes:
 *
 * <ul>
 *   <li>a private static {@code MethodDescriptor} constant and its public {@code get<Rpc>Method()}
 *       accessor;
 *   <li>an overridable method on the server base class that answers {@code UNIMPLEMENTED} until
 *       overridden, bound in {@code bindService()} by a method reference;
 *   <li>a method on the async stub, and for unary and server-streaming rpcs, on the blocking stub.
 * </ul>
 *
 * <p>The class also embeds the {@code .proto} file's descriptor ({@link GrpcDescriptorData}) as the
 * schema descriptor gRPC server reflection reads.
 */
public final class GrpcServiceSourceMapping {

  private static final String GRPC = "io.grpc";
  private static final String GRPC_STUB = "io.grpc.stub";
  private static final TypeRef.Named METHOD_DESCRIPTOR = TypeRef.named(GRPC, "MethodDescriptor");
  private static final TypeRef METHOD_TYPE = METHOD_DESCRIPTOR.sub("MethodType");
  private static final TypeRef SERVICE_DESCRIPTOR = TypeRef.named(GRPC, "ServiceDescriptor");
  private static final TypeRef SERVER_SERVICE_DEFINITION =
      TypeRef.named(GRPC, "ServerServiceDefinition");
  private static final TypeRef BINDABLE_SERVICE = TypeRef.named(GRPC, "BindableService");
  private static final TypeRef CHANNEL = TypeRef.named(GRPC, "Channel");
  private static final TypeRef CALL_OPTIONS = TypeRef.named(GRPC, "CallOptions");
  private static final TypeRef.Named STREAM_OBSERVER = TypeRef.named(GRPC_STUB, "StreamObserver");
  private static final TypeRef SERVER_CALLS = TypeRef.named(GRPC_STUB, "ServerCalls");
  private static final TypeRef CLIENT_CALLS = TypeRef.named(GRPC_STUB, "ClientCalls");
  private static final TypeRef.Named ABSTRACT_ASYNC_STUB =
      TypeRef.named(GRPC_STUB, "AbstractAsyncStub");
  private static final TypeRef.Named ABSTRACT_BLOCKING_STUB =
      TypeRef.named(GRPC_STUB, "AbstractBlockingStub");
  private static final TypeRef.Named ITERATOR = TypeRef.named("java.util", "Iterator");
  private static final TypeRef RECORDBUF_GRPC = TypeRef.of("bijnagte.recordbuf.grpc.RecordbufGrpc");
  private static final TypeRef SOURCE =
      TypeRef.named("bijnagte.recordbuf.grpc", "FileDescriptors").sub("Source");
  private static final TypeRef FILE_DESCRIPTORS =
      TypeRef.of("bijnagte.recordbuf.grpc.FileDescriptors");
  private static final TypeRef WKT_WRAP =
      TypeRef.named("bijnagte.recordbuf.runtime.wkt", "Wkt").sub("Wrap");

  /** Names a generated stub method may not take: they would clash with the stub base classes. */
  private static final Set<String> RESERVED =
      Set.of(
          "bindService",
          "build",
          "clone",
          "equals",
          "finalize",
          "getCallOptions",
          "getChannel",
          "getClass",
          "hashCode",
          "notify",
          "notifyAll",
          "toString",
          "wait",
          "withCallCredentials",
          "withChannel",
          "withCompression",
          "withDeadline",
          "withDeadlineAfter",
          "withExecutor",
          "withInterceptors",
          "withMaxInboundMessageSize",
          "withMaxOutboundMessageSize",
          "withOnReadyThreshold",
          "withOption",
          "withWaitForReady");

  private GrpcServiceSourceMapping() {}

  /** The generated class name for {@code service}: {@code <Service>Grpc}. */
  public static String className(Service service) {
    return JavaNames.cap(service.name()) + "Grpc";
  }

  /**
   * The {@code <Service>Grpc} source for {@code service}.
   *
   * @param service the service
   * @param javaPackage the Java package the class goes in (the proto file's)
   * @param protoFileName the name of the {@code .proto} file declaring the service
   * @param descriptorChunks the embedded descriptor data, see {@link GrpcDescriptorData}
   * @param formatter the formatter the rendered source passes through
   * @return the formatted Java source
   * @throws IllegalStateException when an rpc uses a message that has no gRPC marshaller
   */
  public static String generate(
      Service service,
      String javaPackage,
      String protoFileName,
      List<String> descriptorChunks,
      Formatter formatter) {
    return generate(
        service,
        javaPackage,
        protoFileName,
        descriptorChunks,
        formatter,
        PluginParameters.ProtoMode.DIRECT,
        new FileTable());
  }

  /**
   * The {@code <Service>Grpc} source for {@code service} in the run's proto {@code mode}: {@code
   * direct} and {@code both} marshal through the recordbuf codec, {@code native} through the
   * record's {@code Interop} adapter and protobuf-java. {@code table} resolves each message's
   * protobuf-java reference package in {@code native} mode.
   *
   * @param service the service
   * @param javaPackage the Java package the class goes in (the proto file's)
   * @param protoFileName the name of the {@code .proto} file declaring the service
   * @param descriptorChunks the embedded descriptor data, see {@link GrpcDescriptorData}
   * @param formatter the formatter the rendered source passes through
   * @param mode the run-wide proto mode
   * @param table the request's type-resolution table
   * @return the formatted Java source
   * @throws IllegalStateException when an rpc uses a message that has no gRPC marshaller
   */
  public static String generate(
      Service service,
      String javaPackage,
      String protoFileName,
      List<String> descriptorChunks,
      Formatter formatter,
      PluginParameters.ProtoMode mode,
      FileTable table) {
    for (Service.Rpc rpc : service.rpcs()) {
      requireSupported(service, rpc, "request", rpc.request());
      requireSupported(service, rpc, "response", rpc.response());
    }
    String className = className(service);
    TypeRef.Named self = TypeRef.named(javaPackage, className);
    TypeRef.Named implBase = self.sub(JavaNames.cap(service.name()) + "ImplBase");
    TypeRef.Named stub = self.sub(JavaNames.cap(service.name()) + "Stub");
    TypeRef.Named blockingStub = self.sub(JavaNames.cap(service.name()) + "BlockingStub");

    ClassSpec.Builder grpc =
        J.classType(self)
            .public_()
            .final_()
            .javadoc(
                GeneratedDocs.type(
                    null,
                    J.doc(
                        "gRPC stubs for the @S0 service: the method descriptors, the server base"
                            + " class and the client stubs.",
                        service.fullName())));

    grpc.field(
        J.field(TypeRef.STRING, "SERVICE_NAME")
            .public_()
            .static_()
            .final_()
            .javadoc(J.doc("The full name of the service."))
            .initializer(J.stringLiteral(service.fullName()))
            .build());
    grpc.field(
        J.field(SOURCE, "DESCRIPTOR")
            .private_()
            .static_()
            .final_()
            .initializer(descriptorSource(protoFileName, descriptorChunks))
            .build());
    List<Formattable> serviceArgs = new ArrayList<>();
    serviceArgs.add(J.raw("SERVICE_NAME"));
    serviceArgs.add(J.raw("DESCRIPTOR"));
    for (Service.Rpc rpc : service.rpcs()) {
      grpc.field(
          J.field(methodDescriptorType(rpc), constantName(rpc))
              .private_()
              .static_()
              .final_()
              .initializer(methodDescriptor(rpc, mode, table))
              .build());
      serviceArgs.add(J.raw("@N0", constantName(rpc)));
    }
    grpc.field(
        J.field(SERVICE_DESCRIPTOR, "SERVICE_DESCRIPTOR")
            .private_()
            .static_()
            .final_()
            .initializer(J.raw("@T0.service(@E1)", RECORDBUF_GRPC, J.commaList(serviceArgs)))
            .build());

    grpc.constructor(J.constructor().private_().build());

    for (Service.Rpc rpc : service.rpcs()) {
      grpc.method(
          J.method("get" + JavaNames.cap(methodName(rpc)) + "Method")
              .public_()
              .static_()
              .returns(methodDescriptorType(rpc))
              .javadoc(J.doc("The descriptor of the @S0 rpc.", rpc.name()))
              .body(J.ret("@N0", constantName(rpc)))
              .build());
    }
    grpc.method(
        J.method("getServiceDescriptor")
            .public_()
            .static_()
            .returns(SERVICE_DESCRIPTOR)
            .javadoc(J.doc("The descriptor of the service."))
            .body(J.ret("SERVICE_DESCRIPTOR"))
            .build());
    grpc.method(
        J.method("newStub")
            .public_()
            .static_()
            .returns(stub)
            .param(CHANNEL, "channel")
            .javadoc(J.doc("A new async stub that supports every rpc of the service."))
            .body(J.ret("@T0.newStub(@T0::new, channel)", stub))
            .build());
    grpc.method(
        J.method("newBlockingStub")
            .public_()
            .static_()
            .returns(blockingStub)
            .param(CHANNEL, "channel")
            .javadoc(J.doc("A new blocking stub for the unary and server-streaming rpcs."))
            .body(J.ret("@T0.newStub(@T0::new, channel)", blockingStub))
            .build());

    grpc.nested(
        implBase(service, implBase), stub(service, stub), blockingStub(service, blockingStub));

    return GeneratedFiles.javaSource(protoFileName, javaPackage, grpc.build(), formatter);
  }

  private static void requireSupported(
      Service service, Service.Rpc rpc, String side, Service.MessageType type) {
    if (type.unsupported()) {
      throw new IllegalStateException(
          "gRPC: the "
              + side
              + " of rpc "
              + service.fullName()
              + "."
              + rpc.name()
              + " is "
              + type.protoFqn()
              + ", which has no gRPC marshaller; use a message that wraps it, or turn"
              + " recordbuf.grpc off for this file");
    }
  }

  // --- server base class ---

  private static ClassSpec implBase(Service service, TypeRef.Named implBase) {
    ClassSpec.Builder base =
        J.classType(implBase)
            .public_()
            .abstract_()
            .static_()
            .implement(BINDABLE_SERVICE)
            .javadoc(
                GeneratedDocs.type(
                    service.comment(),
                    J.doc(
                        "The server base class of the @S0 service. Extend it and override the rpcs"
                            + " the server implements; the others answer UNIMPLEMENTED.",
                        service.fullName())));
    List<Formattable> adds = new ArrayList<>();
    for (Service.Rpc rpc : service.rpcs()) {
      String name = methodName(rpc);
      String constant = constantName(rpc);
      Method.Builder method = J.method(name).public_().javadoc(rpcDoc(rpc));
      if (streamsRequests(rpc)) {
        method
            .returns(observer(requestType(rpc)))
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                J.ret(
                    "@T0.asyncUnimplementedStreamingCall(@N1, responseObserver)",
                    SERVER_CALLS,
                    constant));
      } else {
        method
            .returns(TypeRef.Primitive.VOID)
            .param(requestType(rpc), "request")
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                J.expr(
                    "@T0.asyncUnimplementedUnaryCall(@N1, responseObserver)",
                    SERVER_CALLS,
                    constant));
      }
      base.method(method.build());
      adds.add(
          J.raw(
              ".addMethod(@N0, @T1.@N2(this::@N3))",
              constant,
              SERVER_CALLS,
              serverCall(rpc.kind()),
              name));
    }
    base.method(
        J.method("bindService")
            .override()
            .public_()
            .final_()
            .returns(SERVER_SERVICE_DEFINITION)
            .body(
                J.ret(
                    "@T0.builder(SERVICE_DESCRIPTOR)@E1.build()",
                    SERVER_SERVICE_DEFINITION,
                    J.raw(joinTemplate(adds.size()), adds.toArray())))
            .build());
    return base.build();
  }

  // --- client stubs ---

  private static ClassSpec stub(Service service, TypeRef.Named stub) {
    ClassSpec.Builder spec =
        stubShell(
            stub,
            ABSTRACT_ASYNC_STUB,
            J.doc(
                "The async client stub of the @S0 service, for every rpc. Responses arrive on a"
                    + " StreamObserver.",
                service.fullName()));
    for (Service.Rpc rpc : service.rpcs()) {
      RawExpr call = J.raw("getChannel().newCall(@N0, getCallOptions())", constantName(rpc));
      Method.Builder method = J.method(methodName(rpc)).public_().javadoc(rpcDoc(rpc));
      if (streamsRequests(rpc)) {
        method
            .returns(observer(requestType(rpc)))
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                J.ret(
                    "@T0.@N1(@E2, responseObserver)",
                    CLIENT_CALLS,
                    rpc.kind() == Service.Kind.BIDI_STREAMING
                        ? "asyncBidiStreamingCall"
                        : "asyncClientStreamingCall",
                    call));
      } else {
        method
            .returns(TypeRef.Primitive.VOID)
            .param(requestType(rpc), "request")
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                J.expr(
                    "@T0.@N1(@E2, request, responseObserver)",
                    CLIENT_CALLS,
                    rpc.kind() == Service.Kind.SERVER_STREAMING
                        ? "asyncServerStreamingCall"
                        : "asyncUnaryCall",
                    call));
      }
      spec.method(method.build());
    }
    return spec.build();
  }

  private static ClassSpec blockingStub(Service service, TypeRef.Named stub) {
    ClassSpec.Builder spec =
        stubShell(
            stub,
            ABSTRACT_BLOCKING_STUB,
            J.doc(
                "The blocking client stub of the @S0 service, for its unary and server-streaming"
                    + " rpcs.",
                service.fullName()));
    for (Service.Rpc rpc : service.rpcs()) {
      if (streamsRequests(rpc)) {
        continue;
      }
      boolean serverStreaming = rpc.kind() == Service.Kind.SERVER_STREAMING;
      spec.method(
          J.method(methodName(rpc))
              .public_()
              .javadoc(rpcDoc(rpc))
              .returns(
                  serverStreaming ? ITERATOR.withGenerics(responseType(rpc)) : responseType(rpc))
              .param(requestType(rpc), "request")
              .body(
                  J.ret(
                      "@T0.@N1(getChannel(), @N2, getCallOptions(), request)",
                      CLIENT_CALLS,
                      serverStreaming ? "blockingServerStreamingCall" : "blockingUnaryCall",
                      constantName(rpc)))
              .build());
    }
    return spec.build();
  }

  /** A stub class: its private constructor and the {@code build} override grpc-java calls. */
  private static ClassSpec.Builder stubShell(
      TypeRef.Named stub, TypeRef.Named base, Javadoc description) {
    return J.classType(stub)
        .public_()
        .static_()
        .final_()
        .extend(base.withGenerics(stub))
        .javadoc(GeneratedDocs.type(null, description))
        .constructor(
            J.constructor()
                .private_()
                .param(CHANNEL, "channel")
                .param(CALL_OPTIONS, "callOptions")
                .body(J.expr("super(channel, callOptions)"))
                .build())
        .method(
            J.method("build")
                .override()
                .visibility(Modifiers.Visibility.PROTECTED)
                .returns(stub)
                .param(CHANNEL, "channel")
                .param(CALL_OPTIONS, "callOptions")
                .body(J.ret("new @T0(channel, callOptions)", stub))
                .build());
  }

  // --- descriptors ---

  private static RawExpr methodDescriptor(
      Service.Rpc rpc, PluginParameters.ProtoMode mode, FileTable table) {
    return J.raw(
        "@T0.method(@T1.@N2, SERVICE_NAME, @S3, @E4, @E5, DESCRIPTOR)",
        RECORDBUF_GRPC,
        METHOD_TYPE,
        // Service.Kind's constants are named after grpc-java's MethodType.
        rpc.kind().name(),
        rpc.name(),
        marshaller(rpc.request(), mode, table),
        marshaller(rpc.response(), mode, table));
  }

  /** The runtime marshaller expression for one side of an rpc. */
  private static RawExpr marshaller(
      Service.MessageType type, PluginParameters.ProtoMode mode, FileTable table) {
    TypeRef javaType = Objects.requireNonNull(type.javaType(), type.protoFqn());
    WellKnownType wkt = type.wkt();
    if (wkt == null) {
      if (mode == PluginParameters.ProtoMode.NATIVE) {
        return J.raw(
            "@T0.marshaller(@T1.class, bytes -> @T2.parseFrom(bytes), @T1.Interop::to, @T1.Interop::from)",
            RECORDBUF_GRPC,
            javaType,
            refType(type, table));
      }
      return J.raw("@T0.marshaller(@T1.class, @T1::fromBytes)", RECORDBUF_GRPC, javaType);
    }
    return switch (wkt) {
      case EMPTY -> J.raw("@T0.empty()", RECORDBUF_GRPC);
      case TIMESTAMP -> J.raw("@T0.timestamp()", RECORDBUF_GRPC);
      case DURATION -> J.raw("@T0.duration()", RECORDBUF_GRPC);
      case FIELD_MASK -> J.raw("@T0.fieldMask()", RECORDBUF_GRPC);
      case BOOL_VALUE,
          INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          STRING_VALUE,
          BYTES_VALUE ->
          J.raw(
              "@T0.wrapper(@T1.@N2, @T3.class)",
              RECORDBUF_GRPC,
              WKT_WRAP,
              Objects.requireNonNull(wkt.wire(), type.protoFqn()).name(),
              javaType);
      case STRUCT, VALUE, LIST_VALUE, ANY, NULL_VALUE ->
          throw new IllegalStateException(type.protoFqn());
    };
  }

  /**
   * The protobuf-java reference type of a record-typed rpc side: the message's proto name and
   * nesting chain in the declaring file's unsuffixed {@code java_package}. Falls back to the
   * record's own package when the table has no declaring file for the type.
   */
  private static TypeRef refType(Service.MessageType type, FileTable table) {
    if (!(type.javaType() instanceof TypeRef.Named record)) {
      return Objects.requireNonNull(type.javaType(), type.protoFqn());
    }
    String fileName = table.fileNameOf(type.protoFqn());
    FileDescriptorProto fdp = fileName == null ? null : table.byName(fileName);
    if (fdp == null) {
      return record;
    }
    // protobuf-java keeps the proto names; the record's start with an upper-case letter.
    String pkg = fdp.getPackage();
    List<String> names =
        List.of(type.protoFqn().substring(pkg.isEmpty() ? 0 : pkg.length() + 1).split("\\."));
    String host = table.protobufJavaHost(fdp, names.getFirst());
    List<String> enclosing =
        Stream.concat(Stream.ofNullable(host), names.stream().limit(names.size() - 1)).toList();
    return new TypeRef.Named(
        table.javaPackageWithoutSuffix(fdp), enclosing, names.getLast(), List.of());
  }

  private static RawExpr descriptorSource(String protoFileName, List<String> chunks) {
    List<Formattable> args = new ArrayList<>();
    args.add(J.stringLiteral(protoFileName));
    for (String chunk : chunks) {
      args.add(J.binaryLiteral(chunk));
    }
    return J.raw("@T0.source(@E1)", FILE_DESCRIPTORS, J.commaList(args));
  }

  // --- names and types ---

  private static TypeRef methodDescriptorType(Service.Rpc rpc) {
    return METHOD_DESCRIPTOR.withGenerics(requestType(rpc), responseType(rpc));
  }

  private static TypeRef requestType(Service.Rpc rpc) {
    return Objects.requireNonNull(rpc.request().javaType(), rpc.request().protoFqn());
  }

  private static TypeRef responseType(Service.Rpc rpc) {
    return Objects.requireNonNull(rpc.response().javaType(), rpc.response().protoFqn());
  }

  private static TypeRef observer(TypeRef type) {
    return STREAM_OBSERVER.withGenerics(type);
  }

  private static boolean streamsRequests(Service.Rpc rpc) {
    return rpc.kind() == Service.Kind.CLIENT_STREAMING || rpc.kind() == Service.Kind.BIDI_STREAMING;
  }

  private static String serverCall(Service.Kind kind) {
    return switch (kind) {
      case UNARY -> "asyncUnaryCall";
      case SERVER_STREAMING -> "asyncServerStreamingCall";
      case CLIENT_STREAMING -> "asyncClientStreamingCall";
      case BIDI_STREAMING -> "asyncBidiStreamingCall";
    };
  }

  /**
   * The Java method name of an rpc: lower camel case ({@code GetPet} becomes {@code getPet}), with
   * a trailing underscore when that would be a reserved word ({@link JavaKeywords}) or clash with a
   * stub base-class method.
   */
  static String methodName(Service.Rpc rpc) {
    String name = JavaNames.component(rpc.name());
    return RESERVED.contains(name) ? name + "_" : JavaKeywords.safe(name);
  }

  /** The constant holding an rpc's descriptor: {@code GetPet} becomes {@code METHOD_GET_PET}. */
  static String constantName(Service.Rpc rpc) {
    StringBuilder out = new StringBuilder("METHOD_");
    String name = rpc.name();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      boolean boundary =
          i > 0
              && Character.isUpperCase(c)
              && (Character.isLowerCase(name.charAt(i - 1))
                  || Character.isDigit(name.charAt(i - 1))
                  || (i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1))));
      if (boundary && out.charAt(out.length() - 1) != '_') {
        out.append('_');
      }
      out.append(c == '_' ? '_' : Character.toUpperCase(c));
    }
    return out.toString().toUpperCase(Locale.ROOT).replaceAll("_+", "_");
  }

  private static Javadoc rpcDoc(Service.Rpc rpc) {
    @Nullable String comment = rpc.comment();
    if (comment != null && !comment.isBlank()) {
      return J.protoComment(comment);
    }
    return J.doc("The @S0 rpc.", rpc.name());
  }

  /** {@code @E0@E1...@E(n-1)}: one sub-expression per chained call, with no separator. */
  private static String joinTemplate(int count) {
    StringBuilder template = new StringBuilder();
    for (int i = 0; i < count; i++) {
      template.append("@E").append(i);
    }
    return template.toString();
  }
}
