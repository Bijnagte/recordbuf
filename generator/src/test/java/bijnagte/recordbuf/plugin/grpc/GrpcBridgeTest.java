package bijnagte.recordbuf.plugin.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.model.FileTable;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.EmptyProto;
import com.google.protobuf.StructProto;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.UnknownFieldSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import javax.tools.Diagnostic.Kind;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * U4 and U5 of the gRPC stubs plan: the bridge emits one {@code <Service>Grpc} per service of a
 * file, nothing for a file without one or with the bridge off, and the output compiles and serves
 * all four rpc types through interceptors over an in-process channel. The fixtures module repeats
 * the end-to-end proof under the full gates, against protoc-gen-grpc-java and reflection.
 */
class GrpcBridgeTest {

  private static final String MESSAGES_FILE = "chat/messages.proto";
  private static final String SERVICE_FILE = "chat/service.proto";

  private static FileDescriptorProto messages() {
    return FileDescriptorProto.newBuilder()
        .setName(MESSAGES_FILE)
        .setPackage("chat.v1")
        .setSyntax("proto3")
        .setOptions(FileOptions.newBuilder().setJavaPackage("chat.model"))
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Line")
                .addField(
                    FieldDescriptorProto.newBuilder()
                        .setName("text")
                        .setJsonName("text")
                        .setNumber(1)
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                        .setType(FieldDescriptorProto.Type.TYPE_STRING)))
        .build();
  }

  private static MethodDescriptorProto rpc(
      String name, String in, String out, boolean clientStreaming, boolean serverStreaming) {
    return MethodDescriptorProto.newBuilder()
        .setName(name)
        .setInputType(in)
        .setOutputType(out)
        .setClientStreaming(clientStreaming)
        .setServerStreaming(serverStreaming)
        .build();
  }

  private static FileDescriptorProto.Builder service() {
    return FileDescriptorProto.newBuilder()
        .setName(SERVICE_FILE)
        .setPackage("chat.v1")
        .setSyntax("proto3")
        .addDependency(MESSAGES_FILE)
        .addDependency("google/protobuf/empty.proto")
        .addDependency("google/protobuf/timestamp.proto")
        .setOptions(FileOptions.newBuilder().setJavaPackage("chat.api"))
        .addService(
            ServiceDescriptorProto.newBuilder()
                .setName("Chat")
                .addMethod(rpc("Say", ".chat.v1.Line", ".chat.v1.Line", false, false))
                .addMethod(rpc("Listen", ".chat.v1.Line", ".chat.v1.Line", false, true))
                .addMethod(rpc("Collect", ".chat.v1.Line", ".chat.v1.Line", true, false))
                .addMethod(rpc("Talk", ".chat.v1.Line", ".chat.v1.Line", true, true))
                .addMethod(
                    rpc(
                        "Ping",
                        ".google.protobuf.Empty",
                        ".google.protobuf.Timestamp",
                        false,
                        false)));
  }

  private static CodeGeneratorResponse generate(String parameter, FileDescriptorProto service) {
    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder()
            .setParameter(parameter)
            .addProtoFile(EmptyProto.getDescriptor().toProto())
            .addProtoFile(TimestampProto.getDescriptor().toProto())
            .addProtoFile(StructProto.getDescriptor().toProto())
            .addProtoFile(messages())
            .addProtoFile(service)
            .addFileToGenerate(MESSAGES_FILE)
            .addFileToGenerate(service.getName())
            .build();
    return new CodeGenerator().generate(request);
  }

  private static Map<String, String> files(CodeGeneratorResponse response) {
    assertFalse(response.hasError(), response.getError());
    Map<String, String> out = new TreeMap<>();
    response.getFileList().forEach(f -> out.put(f.getName(), f.getContent()));
    return out;
  }

  @Test
  void aServiceFileGetsOneClassPerService() {
    Map<String, String> files = files(generate("avro=off", service().build()));
    String chat = files.get("chat/api/ChatGrpc.java");
    assertNotNull(chat, files.keySet().toString());
    assertTrue(
        chat.contains("public abstract static class ChatImplBase implements BindableService"),
        chat);
    assertTrue(
        chat.contains("public static final class ChatStub extends AbstractAsyncStub<"), chat);
    assertTrue(chat.contains("public Iterator<Line> listen(Line request)"), chat);
    assertTrue(chat.contains("public Instant ping(Empty request)"), chat);
    assertTrue(chat.contains("public static final String SERVICE_NAME = \"chat.v1.Chat\";"), chat);
  }

  @Test
  void nativeMarshallersGoThroughTheInteropAdapterNotTheCodec() {
    Map<String, String> files = files(generate("avro=off,proto_mode=native", service().build()));
    String chat = files.get("chat/api/rec/ChatGrpc.java");
    assertNotNull(chat, files.keySet().toString());
    assertTrue(chat.contains("Line.Interop::to"), chat);
    assertTrue(chat.contains("Line.Interop::from"), chat);
    assertTrue(chat.contains("bytes -> MessagesOuterClass.Line.parseFrom(bytes)"), chat);
    assertFalse(chat.contains("::fromBytes"), chat);
    assertFalse(chat.contains("fromBytes"), chat);
    // The well-known-type arms are reused unchanged in native.
    assertTrue(chat.contains("RecordbufGrpc.empty()"), chat);
    assertTrue(chat.contains("RecordbufGrpc.timestamp()"), chat);
    String line = files.get("chat/model/rec/Line.java");
    assertNotNull(line, files.keySet().toString());
    assertTrue(line.contains("Interop"), line);
    assertFalse(line.contains("fromBytes"), line);
  }

  @Test
  void directAndBothMarshallThroughTheCodec() {
    String direct =
        Objects.requireNonNull(
            files(generate("avro=off", service().build())).get("chat/api/ChatGrpc.java"));
    assertTrue(direct.contains("RecordbufGrpc.marshaller(Line.class, Line::fromBytes)"), direct);
    // `both` with an explicit suffix is the same stub as `direct` with that suffix: the
    // interop surface does not change the wire path (KTD6).
    String directSuffixed =
        Objects.requireNonNull(
            files(generate("avro=off,proto_mode=direct,package_suffix=.rec", service().build()))
                .get("chat/api/rec/ChatGrpc.java"));
    String both =
        Objects.requireNonNull(
            files(generate("avro=off,proto_mode=both,package_suffix=.rec", service().build()))
                .get("chat/api/rec/ChatGrpc.java"));
    assertEquals(directSuffixed, both);
    assertTrue(both.contains("RecordbufGrpc.marshaller(Line.class, Line::fromBytes)"), both);
  }

  @Test
  void theBlockingStubOnlyHasUnaryAndServerStreamingRpcs() {
    String chat =
        Objects.requireNonNull(
            files(generate("avro=off", service().build())).get("chat/api/ChatGrpc.java"));
    String blocking = chat.substring(chat.indexOf("class ChatBlockingStub"));
    assertTrue(blocking.contains(" say(Line request)"));
    assertFalse(blocking.contains(" collect("), blocking);
    assertFalse(blocking.contains(" talk("), blocking);
  }

  @Test
  void aFileWithoutAServiceGetsNoGrpcOutput() {
    Map<String, String> files = files(generate("avro=off", service().clearService().build()));
    assertTrue(files.keySet().stream().noneMatch(n -> n.endsWith("Grpc.java")), files.toString());
  }

  @Test
  void theFlagAndTheFileOptionTurnItOff() {
    assertTrue(
        files(generate("avro=off,grpc=off", service().build())).keySet().stream()
            .noneMatch(n -> n.endsWith("Grpc.java")));
    FileDescriptorProto optedOut =
        service()
            .setOptions(
                FileOptions.newBuilder()
                    .setJavaPackage("chat.api")
                    .setUnknownFields(
                        UnknownFieldSet.newBuilder()
                            .addField(
                                50020, UnknownFieldSet.Field.newBuilder().addVarint(0).build())
                            .build()))
            .build();
    assertTrue(
        files(generate("avro=off", optedOut)).keySet().stream()
            .noneMatch(n -> n.endsWith("Grpc.java")));
  }

  @Test
  void aDynamicWellKnownTypeFailsNamingTheRpc() {
    FileDescriptorProto dynamic =
        service()
            .addDependency("google/protobuf/struct.proto")
            .addService(
                ServiceDescriptorProto.newBuilder()
                    .setName("Loose")
                    .addMethod(
                        rpc("Get", ".google.protobuf.Struct", ".chat.v1.Line", false, false)))
            .build();
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> generate("avro=off", dynamic));
    assertTrue(String.valueOf(e.getMessage()).contains("chat.v1.Loose.Get"), e.getMessage());
  }

  @Test
  void aServiceClassClashingWithAMessageFails() {
    FileDescriptorProto clash =
        service().addMessageType(DescriptorProto.newBuilder().setName("ChatGrpc")).build();
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> generate("avro=off", clash));
    assertTrue(String.valueOf(e.getMessage()).contains("ChatGrpc"), e.getMessage());
  }

  @Test
  void aDynamicWellKnownTypeIsFineWhenTheBridgeIsOff() {
    FileDescriptorProto dynamic =
        service()
            .addDependency("google/protobuf/struct.proto")
            .addService(
                ServiceDescriptorProto.newBuilder()
                    .setName("Loose")
                    .addMethod(
                        rpc("Get", ".google.protobuf.Struct", ".chat.v1.Line", false, false)))
            .build();
    assertFalse(generate("avro=off,grpc=off", dynamic).hasError());
  }

  // --- compile and call ---

  /** Serves every rpc of Chat through a client and a server interceptor over in-process gRPC. */
  private static final String DRIVER =
      """
      package e2e;

      import bijnagte.recordbuf.runtime.Empty;
      import chat.api.ChatGrpc;
      import chat.model.Line;
      import io.grpc.CallOptions;
      import io.grpc.Channel;
      import io.grpc.ClientCall;
      import io.grpc.ClientInterceptor;
      import io.grpc.ForwardingServerCallListener;
      import io.grpc.ManagedChannel;
      import io.grpc.Metadata;
      import io.grpc.MethodDescriptor;
      import io.grpc.Server;
      import io.grpc.ServerCall;
      import io.grpc.ServerCallHandler;
      import io.grpc.ServerInterceptor;
      import io.grpc.ServerInterceptors;
      import io.grpc.inprocess.InProcessChannelBuilder;
      import io.grpc.inprocess.InProcessServerBuilder;
      import io.grpc.stub.StreamObserver;
      import java.time.Instant;
      import java.util.ArrayList;
      import java.util.List;
      import java.util.concurrent.CompletableFuture;
      import java.util.concurrent.CopyOnWriteArrayList;
      import java.util.concurrent.TimeUnit;

      public final class Driver {

        static Line line(String text) {
          return Line.builder().text(text).build();
        }

        static final class Service extends ChatGrpc.ChatImplBase {
          @Override
          public void say(Line request, StreamObserver<Line> out) {
            out.onNext(line("echo " + request.text()));
            out.onCompleted();
          }

          @Override
          public void listen(Line request, StreamObserver<Line> out) {
            out.onNext(line(request.text() + "1"));
            out.onNext(line(request.text() + "2"));
            out.onCompleted();
          }

          @Override
          public StreamObserver<Line> collect(StreamObserver<Line> out) {
            StringBuilder all = new StringBuilder();
            return new StreamObserver<>() {
              @Override public void onNext(Line value) { all.append(value.text()); }
              @Override public void onError(Throwable t) {}
              @Override public void onCompleted() {
                out.onNext(line(all.toString()));
                out.onCompleted();
              }
            };
          }

          @Override
          public StreamObserver<Line> talk(StreamObserver<Line> out) {
            return new StreamObserver<>() {
              @Override public void onNext(Line value) { out.onNext(line(value.text().toUpperCase())); }
              @Override public void onError(Throwable t) {}
              @Override public void onCompleted() { out.onCompleted(); }
            };
          }

          @Override
          public void ping(Empty request, StreamObserver<Instant> out) {
            out.onNext(Instant.ofEpochSecond(42));
            out.onCompleted();
          }
        }

        static final class Collector implements StreamObserver<Line> {
          final List<String> texts = new CopyOnWriteArrayList<>();
          final CompletableFuture<List<String>> done = new CompletableFuture<>();
          @Override public void onNext(Line value) { texts.add(value.text()); }
          @Override public void onError(Throwable t) { done.completeExceptionally(t); }
          @Override public void onCompleted() { done.complete(texts); }
        }

        public static List<String> run() throws Exception {
          List<String> seen = new CopyOnWriteArrayList<>();
          ServerInterceptor serverSpy =
              new ServerInterceptor() {
                @Override
                public <Q, R> ServerCall.Listener<Q> interceptCall(
                    ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
                  String name = call.getMethodDescriptor().getBareMethodName();
                  return new ForwardingServerCallListener.SimpleForwardingServerCallListener<Q>(
                      next.startCall(call, headers)) {
                    @Override
                    public void onMessage(Q message) {
                      seen.add("server " + name + " " + message.getClass().getSimpleName());
                      super.onMessage(message);
                    }
                  };
                }
              };
          ClientInterceptor clientSpy =
              new ClientInterceptor() {
                @Override
                public <Q, R> ClientCall<Q, R> interceptCall(
                    MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
                  seen.add("client " + method.getBareMethodName());
                  return next.newCall(method, options);
                }
              };
          String name = InProcessServerBuilder.generateName();
          Server server =
              InProcessServerBuilder.forName(name)
                  .directExecutor()
                  .addService(ServerInterceptors.intercept(new Service(), serverSpy))
                  .build()
                  .start();
          ManagedChannel channel =
              InProcessChannelBuilder.forName(name).directExecutor().intercept(clientSpy).build();
          try {
            List<String> results = new ArrayList<>();
            ChatGrpc.ChatBlockingStub blocking = ChatGrpc.newBlockingStub(channel);
            results.add(blocking.say(line("hi")).text());
            blocking.listen(line("x")).forEachRemaining(l -> results.add(l.text()));
            results.add(blocking.ping(Empty.INSTANCE).toString());

            ChatGrpc.ChatStub async = ChatGrpc.newStub(channel);
            Collector collected = new Collector();
            StreamObserver<Line> upload = async.collect(collected);
            upload.onNext(line("a"));
            upload.onNext(line("b"));
            upload.onCompleted();
            results.addAll(collected.done.get(5, TimeUnit.SECONDS));

            Collector talked = new Collector();
            StreamObserver<Line> talk = async.talk(talked);
            talk.onNext(line("c"));
            talk.onNext(line("d"));
            talk.onCompleted();
            results.addAll(talked.done.get(5, TimeUnit.SECONDS));

            results.add(String.valueOf(ChatGrpc.getServiceDescriptor().getSchemaDescriptor() != null));
            results.addAll(seen);
            return results;
          } finally {
            channel.shutdownNow();
            server.shutdownNow();
          }
        }
      }
      """;

  @Test
  @SuppressWarnings("unchecked")
  void theGeneratedStubsCompileAndServeEveryRpcKind() throws Exception {
    CodeGeneratorResponse response = generate("avro=off", service().build());
    List<JavaFileObject> units = new ArrayList<>();
    files(response)
        .forEach((name, content) -> {
          if (name.endsWith(".java")) {
            units.add(source(name, content));
          }
        });
    units.add(source("e2e/Driver.java", DRIVER));

    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not a JRE) is required for this test");
    var diagnostics = new DiagnosticCollector<JavaFileObject>();
    var fileManager = compiler.getStandardFileManager(diagnostics, null, null);
    fileManager.setLocation(
        StandardLocation.CLASS_PATH,
        Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(File::new)
            .toList());
    Path classes = Files.createTempDirectory("recordbuf-grpc-e2e");
    boolean ok =
        compiler
            .getTask(
                null,
                fileManager,
                diagnostics,
                List.of("-d", classes.toString(), "-proc:none", "-Xlint:all", "-Xlint:-processing"),
                null,
                units)
            .call();
    assertTrue(ok, "the generated sources must compile:\n" + diagnostics.getDiagnostics());
    assertTrue(
        diagnostics.getDiagnostics().stream()
            .filter(d -> !d.getSource().getName().contains("Driver"))
            .noneMatch(d -> d.getKind() == Kind.WARNING),
        "the generated sources must compile without warnings:\n" + diagnostics.getDiagnostics());

    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {classes.toUri().toURL()}, GrpcBridgeTest.class.getClassLoader())) {
      List<String> results =
          (List<String>) loader.loadClass("e2e.Driver").getMethod("run").invoke(null);
      assertEquals(
          List.of("echo hi", "x1", "x2", "1970-01-01T00:00:42Z", "ab", "C", "D", "true"),
          results.subList(0, 8));
      List<String> seen = results.subList(8, results.size());
      for (String rpc : List.of("Say", "Listen", "Ping", "Collect", "Talk")) {
        assertTrue(seen.contains("client " + rpc), seen.toString());
      }
      assertTrue(seen.contains("server Say Line"), seen.toString());
      assertTrue(seen.contains("server Talk Line"), seen.toString());
      assertTrue(seen.contains("server Ping Empty"), seen.toString());
    }
  }

  @Test
  void anUnknownImportCannotBeEmbedded() {
    FileDescriptorProto orphan = service().addDependency("missing/thing.proto").build();
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> GrpcDescriptorData.chunks(table(orphan), SERVICE_FILE));
    assertTrue(String.valueOf(e.getMessage()).contains("missing/thing.proto"));
  }

  private static FileTable table(FileDescriptorProto service) {
    FileTable table = new FileTable("");
    table.addAll(List.of(messages(), service));
    return table;
  }

  private static JavaFileObject source(String path, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }
}
