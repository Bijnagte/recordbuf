package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the real protoc: the request must be what protoc itself would hand a plugin. */
class RequestBuilderTest {

  private static Path includeDir;

  @BeforeAll
  static void extractIncludes() throws IOException {
    includeDir =
        new ProtocCache(
                Files.createTempDirectory("recordbuf-test-cache"),
                ProtocCache.classpath(),
                Platform.current().orElseThrow())
            .includeDir();
  }

  private static RequestBuilder builder() {
    return new RequestBuilder(HostProtoc.path(), includeDir);
  }

  private static Path write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.writeString(file, text);
  }

  @Test
  void directoryWithAnImportBuildsAFullRequest(@TempDir Path tmp) throws IOException {
    write(
        tmp.resolve("acme/common.proto"),
        "syntax = \"proto3\";\npackage acme;\nmessage Id { string v = 1; }\n");
    write(
        tmp.resolve("acme/order.proto"),
        """
        syntax = "proto3";
        package acme;
        import "acme/common.proto";
        import "google/protobuf/timestamp.proto";
        // An order.
        message Order {
          // The id.
          Id id = 1;
          google.protobuf.Timestamp placed = 2;
        }
        """);
    ProtoInputs in = ProtoInputs.discover(List.of(tmp), List.of());

    CodeGeneratorRequest req = builder().build(in, "graphql=on");

    assertEquals(List.of("acme/common.proto", "acme/order.proto"), req.getFileToGenerateList());
    assertEquals("graphql=on", req.getParameter());
    List<String> names = req.getProtoFileList().stream().map(FileDescriptorProto::getName).toList();
    assertTrue(
        names.indexOf("google/protobuf/timestamp.proto") < names.indexOf("acme/order.proto"));
    assertTrue(names.indexOf("acme/common.proto") < names.indexOf("acme/order.proto"));
  }

  @Test
  void commentsComeFromSourceInfoOnlyForGeneratedFiles(@TempDir Path tmp) throws IOException {
    write(
        tmp.resolve("a.proto"),
        "syntax = \"proto3\";\nimport \"google/protobuf/timestamp.proto\";\n// Doc.\nmessage A { google.protobuf.Timestamp t = 1; }\n");
    CodeGeneratorRequest req = builder().build(ProtoInputs.discover(List.of(tmp), List.of()), "");
    FileDescriptorProto a =
        req.getProtoFileList().stream()
            .filter(f -> f.getName().equals("a.proto"))
            .findFirst()
            .orElseThrow();
    FileDescriptorProto ts =
        req.getProtoFileList().stream()
            .filter(f -> f.getName().equals("google/protobuf/timestamp.proto"))
            .findFirst()
            .orElseThrow();
    assertTrue(a.getSourceCodeInfo().getLocationCount() > 0, "generated file keeps its comments");
    assertFalse(ts.hasSourceCodeInfo(), "protoc sends source info only for files to generate");
  }

  @Test
  void theOptionsProtoResolvesWithoutAnyIncludeFlag(@TempDir Path tmp) throws IOException {
    write(
        tmp.resolve("o.proto"),
        "syntax = \"proto3\";\nimport \"recordbuf_options.proto\";\nmessage O { string v = 1; }\n");
    CodeGeneratorRequest req = builder().build(ProtoInputs.discover(List.of(tmp), List.of()), "");
    assertTrue(
        req.getProtoFileList().stream()
            .anyMatch(f -> f.getName().equals("recordbuf_options.proto")));
    assertEquals(List.of("o.proto"), req.getFileToGenerateList());
  }

  @Test
  void aSyntaxErrorSurfacesProtocsMessageWithTheFile(@TempDir Path tmp) throws IOException {
    write(tmp.resolve("bad.proto"), "syntax = \"proto3\";\nmessage {\n");
    var e =
        assertThrows(
            ProtocFailedException.class,
            () -> builder().build(ProtoInputs.discover(List.of(tmp), List.of()), ""));
    assertTrue(e.getMessage().contains("bad.proto"), e.getMessage());
  }

  @Test
  void aMissingImportNamesTheImportingFile(@TempDir Path tmp) throws IOException {
    write(tmp.resolve("a.proto"), "syntax = \"proto3\";\nimport \"nope.proto\";\n");
    var e =
        assertThrows(
            ProtocFailedException.class,
            () -> builder().build(ProtoInputs.discover(List.of(tmp), List.of()), ""));
    assertTrue(e.getMessage().contains("nope.proto"), e.getMessage());
  }

  @Test
  void javaOutRunsInTheSameProtocInvocationAndAddsTheOptionsProtoOnlyWhenImported(@TempDir Path tmp)
      throws IOException {
    write(tmp.resolve("protos/plain.proto"), "syntax = \"proto3\";\nmessage P { string v = 1; }\n");
    write(
        tmp.resolve("protos/o.proto"),
        "syntax = \"proto3\";\nimport public \"recordbuf_options.proto\";\nmessage O { string v = 1; }\n");
    Path javaOut = tmp.resolve("java");

    CodeGeneratorRequest plain =
        builder()
            .build(
                ProtoInputs.discover(List.of(tmp.resolve("protos/plain.proto")), List.of()),
                "",
                Optional.of(javaOut));
    assertTrue(Files.exists(javaOut.resolve("Plain.java")));
    assertFalse(Files.exists(javaOut.resolve("recordbuf")));
    assertEquals(List.of("plain.proto"), plain.getFileToGenerateList());

    CodeGeneratorRequest withOptions =
        builder()
            .build(
                ProtoInputs.discover(List.of(tmp.resolve("protos/o.proto")), List.of()),
                "",
                Optional.of(javaOut));
    assertTrue(Files.exists(javaOut.resolve("recordbuf/RecordbufOptions.java")));
    assertEquals(List.of("o.proto"), withOptions.getFileToGenerateList());
  }
}
