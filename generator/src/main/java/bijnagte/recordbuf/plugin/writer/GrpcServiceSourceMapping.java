package bijnagte.recordbuf.plugin.writer;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.CommaList;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Modifiers;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.StringLiteral;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Service;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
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

  /** The Java keywords and literals a method name may not be. */
  private static final Set<String> KEYWORDS =
      Set.of(
          "abstract",
          "assert",
          "boolean",
          "break",
          "byte",
          "case",
          "catch",
          "char",
          "class",
          "const",
          "continue",
          "default",
          "do",
          "double",
          "else",
          "enum",
          "extends",
          "false",
          "final",
          "finally",
          "float",
          "for",
          "goto",
          "if",
          "implements",
          "import",
          "instanceof",
          "int",
          "interface",
          "long",
          "native",
          "new",
          "null",
          "package",
          "private",
          "protected",
          "public",
          "return",
          "short",
          "static",
          "strictfp",
          "super",
          "switch",
          "synchronized",
          "this",
          "throw",
          "throws",
          "transient",
          "true",
          "try",
          "void",
          "volatile",
          "while",
          "var",
          "yield",
          "record",
          "sealed",
          "permits");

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
        ClassSpec.named(self)
            .public_()
            .final_()
            .javadoc(
                GeneratedDocs.type(
                    null,
                    "gRPC stubs for the "
                        + service.fullName()
                        + " service: the method descriptors, the server base class and the client"
                        + " stubs."));

    grpc.field(
        Component.type(TypeRef.STRING, "SERVICE_NAME")
            .public_()
            .static_()
            .final_()
            .javadoc(Javadoc.builder().text("The full name of the service.").build())
            .initializer(new StringLiteral(service.fullName()))
            .build());
    grpc.field(
        Component.type(SOURCE, "DESCRIPTOR")
            .private_()
            .static_()
            .final_()
            .initializer(descriptorSource(protoFileName, descriptorChunks))
            .build());
    List<Object> methodConstants = new ArrayList<>();
    for (Service.Rpc rpc : service.rpcs()) {
      grpc.field(
          Component.type(methodDescriptorType(rpc), constantName(rpc))
              .private_()
              .static_()
              .final_()
              .initializer(methodDescriptor(rpc))
              .build());
      methodConstants.add(constantName(rpc));
    }
    List<Object> serviceArgs = new ArrayList<>();
    serviceArgs.add("SERVICE_NAME");
    serviceArgs.add("DESCRIPTOR");
    serviceArgs.addAll(methodConstants);
    grpc.field(
        Component.type(SERVICE_DESCRIPTOR, "SERVICE_DESCRIPTOR")
            .private_()
            .static_()
            .final_()
            .initializer(RawExpr.of("@0.service(@1)", RECORDBUF_GRPC, CommaList.of(serviceArgs)))
            .build());

    grpc.constructor(Constructor.builder().private_().build());

    for (Service.Rpc rpc : service.rpcs()) {
      grpc.method(
          Method.named("get" + JavaNames.cap(methodName(rpc)) + "Method")
              .public_()
              .static_()
              .returnType(methodDescriptorType(rpc))
              .javadoc(
                  Javadoc.builder().text("The descriptor of the ", rpc.name(), " rpc.").build())
              .body(Element.ret("@0", constantName(rpc)))
              .build());
    }
    grpc.method(
        Method.named("getServiceDescriptor")
            .public_()
            .static_()
            .returnType(SERVICE_DESCRIPTOR)
            .javadoc(Javadoc.builder().text("The descriptor of the service.").build())
            .body(Element.ret("SERVICE_DESCRIPTOR"))
            .build());
    grpc.method(
        Method.named("newStub")
            .public_()
            .static_()
            .returnType(stub)
            .param(CHANNEL, "channel")
            .javadoc(
                Javadoc.builder()
                    .text("A new async stub that supports every rpc of the service.")
                    .build())
            .body(Element.ret("@0.newStub(@0::new, channel)", stub))
            .build());
    grpc.method(
        Method.named("newBlockingStub")
            .public_()
            .static_()
            .returnType(blockingStub)
            .param(CHANNEL, "channel")
            .javadoc(
                Javadoc.builder()
                    .text("A new blocking stub for the unary and server-streaming rpcs.")
                    .build())
            .body(Element.ret("@0.newStub(@0::new, channel)", blockingStub))
            .build());

    grpc.nested(
        implBase(service, implBase), stub(service, stub), blockingStub(service, blockingStub));

    Javadoc header =
        Javadoc.builder()
            .text("Generated by recordbuf -- DO NOT EDIT.\nProto: ", protoFileName)
            .build();
    JavaFile javaFile =
        new JavaFile(javaPackage, header, grpc.build(), new TypeCollector(javaPackage));
    return SourceRenderer.render(javaFile, formatter);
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
        ClassSpec.named(implBase)
            .public_()
            .abstract_()
            .static_()
            .impl(BINDABLE_SERVICE)
            .javadoc(
                GeneratedDocs.type(
                    service.comment(),
                    "The server base class of the "
                        + service.fullName()
                        + " service. Extend it and override the rpcs the server implements; the"
                        + " others answer UNIMPLEMENTED."));
    List<RawExpr> adds = new ArrayList<>();
    for (Service.Rpc rpc : service.rpcs()) {
      String name = methodName(rpc);
      String constant = constantName(rpc);
      Method.Builder method = Method.named(name).public_().javadoc(rpcDoc(rpc));
      if (streamsRequests(rpc)) {
        method
            .returnType(observer(requestType(rpc)))
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                Element.ret(
                    "@0.asyncUnimplementedStreamingCall(@1, responseObserver)",
                    SERVER_CALLS,
                    constant));
      } else {
        method
            .returnType(TypeRef.Primitive.VOID)
            .param(requestType(rpc), "request")
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                Element.expr(
                    "@0.asyncUnimplementedUnaryCall(@1, responseObserver)",
                    SERVER_CALLS,
                    constant));
      }
      base.method(method.build());
      adds.add(
          RawExpr.of(
              ".addMethod(@0, @1.@2(this::@3))",
              constant,
              SERVER_CALLS,
              serverCall(rpc.kind()),
              name));
    }
    base.method(
        Method.named("bindService")
            .override(true)
            .public_()
            .final_()
            .returnType(SERVER_SERVICE_DEFINITION)
            .body(
                Element.ret(
                    "@0.builder(SERVICE_DESCRIPTOR)@1.build()",
                    SERVER_SERVICE_DEFINITION,
                    RawExpr.of(joinTemplate(adds.size()), adds)))
            .build());
    return base.build();
  }

  // --- client stubs ---

  private static ClassSpec stub(Service service, TypeRef.Named stub) {
    ClassSpec.Builder spec =
        stubShell(
            stub,
            ABSTRACT_ASYNC_STUB,
            "The async client stub of the "
                + service.fullName()
                + " service, for every rpc. Responses arrive on a StreamObserver.");
    for (Service.Rpc rpc : service.rpcs()) {
      RawExpr call = RawExpr.of("getChannel().newCall(@0, getCallOptions())", constantName(rpc));
      Method.Builder method = Method.named(methodName(rpc)).public_().javadoc(rpcDoc(rpc));
      if (streamsRequests(rpc)) {
        method
            .returnType(observer(requestType(rpc)))
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                Element.ret(
                    "@0.@1(@2, responseObserver)",
                    CLIENT_CALLS,
                    rpc.kind() == Service.Kind.BIDI_STREAMING
                        ? "asyncBidiStreamingCall"
                        : "asyncClientStreamingCall",
                    call));
      } else {
        method
            .returnType(TypeRef.Primitive.VOID)
            .param(requestType(rpc), "request")
            .param(observer(responseType(rpc)), "responseObserver")
            .body(
                Element.expr(
                    "@0.@1(@2, request, responseObserver)",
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
            "The blocking client stub of the "
                + service.fullName()
                + " service, for its unary and server-streaming rpcs.");
    for (Service.Rpc rpc : service.rpcs()) {
      if (streamsRequests(rpc)) continue;
      boolean serverStreaming = rpc.kind() == Service.Kind.SERVER_STREAMING;
      spec.method(
          Method.named(methodName(rpc))
              .public_()
              .javadoc(rpcDoc(rpc))
              .returnType(
                  serverStreaming ? ITERATOR.withGenerics(responseType(rpc)) : responseType(rpc))
              .param(requestType(rpc), "request")
              .body(
                  Element.ret(
                      "@0.@1(getChannel(), @2, getCallOptions(), request)",
                      CLIENT_CALLS,
                      serverStreaming ? "blockingServerStreamingCall" : "blockingUnaryCall",
                      constantName(rpc)))
              .build());
    }
    return spec.build();
  }

  /** A stub class: its private constructor and the {@code build} override grpc-java calls. */
  private static ClassSpec.Builder stubShell(
      TypeRef.Named stub, TypeRef.Named base, String description) {
    return ClassSpec.named(stub)
        .public_()
        .static_()
        .final_()
        .extend(base.withGenerics(stub))
        .javadoc(GeneratedDocs.type(null, description))
        .constructor(
            Constructor.builder()
                .private_()
                .param(CHANNEL, "channel")
                .param(CALL_OPTIONS, "callOptions")
                .body(Element.expr("super(channel, callOptions)"))
                .build())
        .method(
            Method.named("build")
                .override(true)
                .visibility(Modifiers.Visibility.PROTECTED)
                .returnType(stub)
                .param(CHANNEL, "channel")
                .param(CALL_OPTIONS, "callOptions")
                .body(Element.ret("new @0(channel, callOptions)", stub))
                .build());
  }

  // --- descriptors ---

  private static RawExpr methodDescriptor(Service.Rpc rpc) {
    return RawExpr.of(
        "@0.method(@1.@2, SERVICE_NAME, @3, @4, @5, DESCRIPTOR)",
        RECORDBUF_GRPC,
        METHOD_TYPE,
        methodType(rpc.kind()),
        new StringLiteral(rpc.name()),
        marshaller(rpc.request()),
        marshaller(rpc.response()));
  }

  /** The runtime marshaller expression for one side of an rpc. */
  private static RawExpr marshaller(Service.MessageType type) {
    TypeRef javaType = Objects.requireNonNull(type.javaType(), type.protoFqn());
    WellKnownTypes.Entry wkt = type.wkt();
    if (wkt == null) {
      return RawExpr.of("@0.marshaller(@1::fromBytes)", RECORDBUF_GRPC, javaType);
    }
    return switch (wkt.kind()) {
      case STRUCTURED ->
          RawExpr.of("@0.@1()", RECORDBUF_GRPC, structuredMarshaller(type.protoFqn()));
      case WRAPPER, BYTES_WRAPPER ->
          RawExpr.of(
              "@0.wrapper(@1.@2, @3.class)",
              RECORDBUF_GRPC,
              WKT_WRAP,
              Objects.requireNonNull(wkt.wire(), type.protoFqn()).name(),
              javaType);
      case DYNAMIC_UNSUPPORTED -> throw new IllegalStateException(type.protoFqn());
    };
  }

  private static String structuredMarshaller(String protoFqn) {
    return switch (protoFqn) {
      case "google.protobuf.Empty" -> "empty";
      case "google.protobuf.Timestamp" -> "timestamp";
      case "google.protobuf.Duration" -> "duration";
      case "google.protobuf.FieldMask" -> "fieldMask";
      default -> throw new IllegalStateException("no gRPC marshaller for " + protoFqn);
    };
  }

  private static RawExpr descriptorSource(String protoFileName, List<String> chunks) {
    List<Object> args = new ArrayList<>();
    args.add(new StringLiteral(protoFileName));
    for (String chunk : chunks) {
      args.add(new BinaryLiteral(chunk));
    }
    return RawExpr.of("@0.source(@1)", FILE_DESCRIPTORS, CommaList.of(args));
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

  private static String methodType(Service.Kind kind) {
    return switch (kind) {
      case UNARY -> "UNARY";
      case SERVER_STREAMING -> "SERVER_STREAMING";
      case CLIENT_STREAMING -> "CLIENT_STREAMING";
      case BIDI_STREAMING -> "BIDI_STREAMING";
    };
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
   * a trailing underscore when that would be a keyword or clash with a stub base-class method.
   */
  static String methodName(Service.Rpc rpc) {
    String name = JavaNames.component(rpc.name());
    return KEYWORDS.contains(name) || RESERVED.contains(name) ? name + "_" : name;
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
      if (boundary && out.charAt(out.length() - 1) != '_') out.append('_');
      out.append(c == '_' ? '_' : Character.toUpperCase(c));
    }
    return out.toString().toUpperCase(Locale.ROOT).replaceAll("_+", "_");
  }

  private static Javadoc rpcDoc(Service.Rpc rpc) {
    @Nullable String comment = rpc.comment();
    if (comment != null && !comment.isBlank()) {
      return Javadoc.builder().text(comment).build();
    }
    return Javadoc.builder().text("The ", rpc.name(), " rpc.").build();
  }

  /** {@code @0@1...@n-1}: one placeholder per chained call. */
  private static String joinTemplate(int count) {
    StringBuilder template = new StringBuilder();
    for (int i = 0; i < count; i++) {
      template.append('@').append(i);
    }
    return template.toString();
  }

  /**
   * A string constant holding binary data as ISO-8859-1 characters, split into short literals
   * joined with {@code +} so the formatter can wrap it. Printable ASCII is kept; every other
   * character is an octal escape, as protobuf-java writes its own embedded descriptors.
   */
  private record BinaryLiteral(String latin1) implements Formattable {

    private static final int PIECE = 40;

    @Override
    public Set<TypeRef> referencedTypes() {
      return Set.of();
    }

    @Override
    public String render(ResolutionContext ctx) {
      List<String> pieces = new ArrayList<>();
      for (int i = 0; i < latin1.length(); i += PIECE) {
        pieces.add(escape(latin1.substring(i, Math.min(latin1.length(), i + PIECE))));
      }
      if (pieces.isEmpty()) pieces.add("\"\"");
      return String.join(" + ", pieces);
    }

    private static String escape(String text) {
      StringBuilder out = new StringBuilder(text.length() + 2).append('"');
      for (int i = 0; i < text.length(); i++) {
        char c = text.charAt(i);
        if (c == '"' || c == '\\') {
          out.append('\\').append(c);
        } else if (c >= 0x20 && c < 0x7f) {
          out.append(c);
        } else {
          out.append('\\')
              .append((char) ('0' + ((c >> 6) & 7)))
              .append((char) ('0' + ((c >> 3) & 7)))
              .append((char) ('0' + (c & 7)));
        }
      }
      return out.append('"').toString();
    }
  }
}
