package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.CliHarness.Result;
import com.google.protobuf.Message;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GenerateCommandTest {

  @Test
  void generatesRecordsIntoTheOutputDirectory(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r = CliHarness.run("generate", protos.toString(), "--out", out.toString());

    assertEquals(0, r.exit(), r.err());
    List<String> files = CliHarness.relativeFiles(out);
    assertTrue(files.stream().anyMatch(f -> f.endsWith("Order.java")), files.toString());
    String order =
        Files.readString(
            out.resolve(
                files.stream().filter(f -> f.endsWith("Order.java")).findFirst().orElseThrow()));
    assertTrue(order.contains("record Order"), order);
    assertTrue(order.contains("An order."), "comments flow from source info");
    assertTrue(r.out().contains(Integer.toString(files.size())), r.out());
  }

  @Test
  void optionFlagsReachTheGenerator(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r = CliHarness.run("generate", protos.toString(), "--out", out.toString(), "--graphql");

    assertEquals(0, r.exit(), r.err());
    assertTrue(
        CliHarness.relativeFiles(out).stream().anyMatch(f -> f.endsWith(".graphqls")),
        "--graphql produces a .graphqls");
  }

  @Test
  void aGeneratorFailureIsPrintedAndExitsOne(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r =
        CliHarness.run(
            "generate",
            protos.toString(),
            "--out",
            out.toString(),
            "--jsonschema",
            "--jsonschema-version=bogus");

    assertEquals(1, r.exit());
    assertTrue(r.err().contains("bogus"), r.err());
    assertEquals(List.of(), CliHarness.relativeFiles(out), "nothing is written on failure");
  }

  @Test
  void aProtocErrorExitsOneWithProtocsMessage(@TempDir Path tmp) throws IOException {
    CliHarness.write(tmp.resolve("p/bad.proto"), "syntax = \"proto3\";\nmessage {\n");
    Result r =
        CliHarness.run(
            "generate", tmp.resolve("p").toString(), "--out", tmp.resolve("o").toString());
    assertEquals(1, r.exit());
    assertTrue(r.err().contains("bad.proto"), r.err());
  }

  @Test
  void aMissingInputIsAUsageError(@TempDir Path tmp) {
    Result r =
        CliHarness.run(
            "generate", tmp.resolve("nope").toString(), "--out", tmp.resolve("o").toString());
    assertEquals(2, r.exit());
    assertTrue(r.err().contains("nope"), r.err());
  }

  @Test
  void outIsRequired(@TempDir Path tmp) throws IOException {
    Result r = CliHarness.run("generate", CliHarness.orderProtos(tmp).toString());
    assertEquals(2, r.exit());
    assertTrue(r.err().contains("--out"), r.err());
  }

  @Test
  void aBrokenProtocOverrideIsReported(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Result r =
        CliHarness.runRaw(
            "generate",
            protos.toString(),
            "--out",
            tmp.resolve("o").toString(),
            "--protoc",
            "/no/such/protoc");
    assertEquals(1, r.exit());
    assertTrue(r.err().contains("--protoc"), r.err());
  }

  @Test
  void resourcesOutTakesEveryNonJavaFileAndSourcesStayUnderOut(@TempDir Path tmp)
      throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");
    Path resources = tmp.resolve("res");

    Result r =
        CliHarness.run(
            "generate",
            protos.toString(),
            "--out",
            out.toString(),
            "--resources-out",
            resources.toString(),
            "--graphql",
            "--jsonschema",
            "--native-image");

    assertEquals(0, r.exit(), r.err());
    List<String> sources = CliHarness.relativeFiles(out);
    List<String> others = CliHarness.relativeFiles(resources);
    assertFalse(sources.isEmpty());
    assertTrue(sources.stream().allMatch(f -> f.endsWith(".java")), sources.toString());
    assertTrue(others.stream().noneMatch(f -> f.endsWith(".java")), others.toString());
    assertTrue(others.stream().anyMatch(f -> f.endsWith(".graphqls")), others.toString());
    assertTrue(others.stream().anyMatch(f -> f.endsWith(".schema.json")), others.toString());
    assertTrue(
        others.stream().anyMatch(f -> f.startsWith("META-INF/native-image/")), others.toString());
    assertTrue(r.out().contains(out.toString()), r.out());
    assertTrue(r.out().contains(resources.toString()), r.out());
  }

  @Test
  void withoutResourcesOutEverythingStaysInTheOneDirectory(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path single = tmp.resolve("single");
    Path split = tmp.resolve("split");
    Path resources = tmp.resolve("res");
    String[] flags = {"--graphql", "--jsonschema", "--native-image"};

    assertEquals(0, run(protos, single, null, flags).exit());
    assertEquals(0, run(protos, split, resources, flags).exit());

    List<String> singleFiles = CliHarness.relativeFiles(single);
    List<String> splitFiles = new ArrayList<>(CliHarness.relativeFiles(split));
    splitFiles.addAll(CliHarness.relativeFiles(resources));
    splitFiles.sort(null);
    assertEquals(singleFiles, splitFiles, "the flag only moves files, it adds and drops none");
    assertTrue(singleFiles.stream().anyMatch(f -> f.endsWith(".graphqls")), singleFiles.toString());
    for (String f : singleFiles) {
      Path moved = f.endsWith(".java") ? split : resources;
      assertEquals(Files.readString(single.resolve(f)), Files.readString(moved.resolve(f)), f);
    }
  }

  private static Result run(Path protos, Path out, Path resourcesOut, String... flags) {
    List<String> args =
        new ArrayList<>(List.of("generate", protos.toString(), "--out", out.toString()));
    if (resourcesOut != null) {
      args.addAll(List.of("--resources-out", resourcesOut.toString()));
    }
    args.addAll(List.of(flags));
    return CliHarness.run(args.toArray(String[]::new));
  }

  @Test
  void protobufJavaOutWritesProtocsClassesAndLeavesTheRecordsUnchanged(@TempDir Path tmp)
      throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path plain = tmp.resolve("plain");
    Path out = tmp.resolve("out");
    Path javaOut = tmp.resolve("pb");

    assertEquals(
        0,
        run(
                protos,
                plain,
                null,
                "--proto-mode",
                "both",
                "--protobuf-java-out",
                tmp.resolve("plainPb").toString())
            .exit());
    Result r =
        CliHarness.run(
            "generate",
            "--proto-mode",
            "both",
            protos.toString(),
            "--out",
            out.toString(),
            "--protobuf-java-out",
            javaOut.toString());

    assertEquals(0, r.exit(), r.err());
    assertEquals(CliHarness.relativeFiles(plain), CliHarness.relativeFiles(out));
    for (String f : CliHarness.relativeFiles(plain)) {
      assertEquals(Files.readString(plain.resolve(f)), Files.readString(out.resolve(f)), f);
    }
    List<String> pb = CliHarness.relativeFiles(javaOut);
    assertTrue(pb.contains("acme/OrderOuterClass.java"), pb.toString());
    assertFalse(pb.stream().anyMatch(f -> f.startsWith("recordbuf/")), pb.toString());
    assertTrue(r.out().contains(javaOut.toString()), r.out());
  }

  @Test
  void protobufJavaOutInDirectModeWritesNoReferenceClasses(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");
    Path javaOut = tmp.resolve("pb");

    Result r =
        CliHarness.run(
            "generate",
            protos.toString(),
            "--out",
            out.toString(),
            "--protobuf-java-out",
            javaOut.toString());

    assertEquals(0, r.exit(), r.err());
    assertFalse(Files.exists(javaOut), "direct mode writes no protobuf-java classes");
  }

  @Test
  void protoModeNativeWithoutProtobufJavaOutWritesReferenceClassesIntoTheMainOutput(
      @TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r =
        CliHarness.run(
            "generate", protos.toString(), "--out", out.toString(), "--proto-mode", "native");

    assertEquals(0, r.exit(), r.err());
    List<String> files = CliHarness.relativeFiles(out);
    assertTrue(files.contains("acme/OrderOuterClass.java"), files.toString());
    assertTrue(files.stream().anyMatch(f -> f.endsWith("Order.java")), files.toString());
  }

  @Test
  void protoModeBothWithoutProtobufJavaOutWritesReferenceClassesIntoTheMainOutput(@TempDir Path tmp)
      throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r =
        CliHarness.run("generate", protos.toString(), "--out", out.toString(), "--proto-mode=both");

    assertEquals(0, r.exit(), r.err());
    List<String> files = CliHarness.relativeFiles(out);
    assertTrue(files.contains("acme/OrderOuterClass.java"), files.toString());
    assertTrue(files.stream().anyMatch(f -> f.endsWith("Order.java")), files.toString());
  }

  @Test
  void protoModeDirectWithoutProtobufJavaOutWritesNoReferenceClasses(@TempDir Path tmp)
      throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r =
        CliHarness.run(
            "generate", protos.toString(), "--out", out.toString(), "--proto-mode", "direct");

    assertEquals(0, r.exit(), r.err());
    List<String> files = CliHarness.relativeFiles(out);
    assertTrue(files.stream().anyMatch(f -> f.endsWith("Order.java")), files.toString());
    assertFalse(files.stream().anyMatch(f -> f.contains("OuterClass")), files.toString());
  }

  @Test
  void protoModeFromOptAlsoDerivesTheProtobufJavaOutput(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Result r =
        CliHarness.run(
            "generate", protos.toString(), "--out", out.toString(), "--opt", "proto_mode=native");

    assertEquals(0, r.exit(), r.err());
    assertTrue(
        CliHarness.relativeFiles(out).contains("acme/OrderOuterClass.java"),
        CliHarness.relativeFiles(out).toString());
  }

  @Test
  void anInputImportingTheOptionsProtoGetsRecordbufOptionsInTheProtobufJavaOutput(@TempDir Path tmp)
      throws IOException {
    Path protos = tmp.resolve("protos");
    CliHarness.write(
        protos.resolve("acme/tagged.proto"),
        """
        syntax = "proto3";
        package acme;
        import "recordbuf_options.proto";
        message Tagged { string id = 1; }
        """);
    Path out = tmp.resolve("out");
    Path javaOut = tmp.resolve("pb");

    Result r =
        CliHarness.run(
            "generate",
            protos.toString(),
            "--out",
            out.toString(),
            "--proto-mode",
            "both",
            "--protobuf-java-out",
            javaOut.toString());

    assertEquals(0, r.exit(), r.err());
    List<String> pb = CliHarness.relativeFiles(javaOut);
    assertTrue(pb.contains("recordbuf/RecordbufOptions.java"), pb.toString());
    assertTrue(
        CliHarness.relativeFiles(out).stream().noneMatch(f -> f.contains("RecordbufOptions")),
        "the recordbuf response has no file for the options proto");
    assertEquals("", compileAgainstProtobufJavaOnly(javaOut, tmp.resolve("classes")));
  }

  @Test
  void aProtobufJavaOutputThatDoesNotImportTheOptionsProtoHasNoRecordbufClasses(@TempDir Path tmp)
      throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path javaOut = tmp.resolve("pb");
    Result r =
        CliHarness.run(
            "generate",
            protos.toString(),
            "--out",
            tmp.resolve("out").toString(),
            "--proto-mode",
            "both",
            "--protobuf-java-out",
            javaOut.toString());
    assertEquals(0, r.exit(), r.err());
    assertEquals("", compileAgainstProtobufJavaOnly(javaOut, tmp.resolve("classes")));
  }

  /** Compiles every .java under {@code dir} with protobuf-java as the only classpath entry. */
  private static String compileAgainstProtobufJavaOnly(Path dir, Path classes) throws IOException {
    Files.createDirectories(classes);
    List<String> args = new ArrayList<>();
    args.addAll(List.of("-d", classes.toString(), "-proc:none", "-classpath", protobufJavaJar()));
    for (String f : CliHarness.relativeFiles(dir)) {
      args.add(dir.resolve(f).toString());
    }
    ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    int exit = compiler.run(null, null, diagnostics, args.toArray(String[]::new));
    return exit == 0 ? "" : diagnostics.toString(StandardCharsets.UTF_8);
  }

  private static String protobufJavaJar() throws IOException {
    try {
      return Path.of(Message.class.getProtectionDomain().getCodeSource().getLocation().toURI())
          .toString();
    } catch (URISyntaxException e) {
      throw new IOException(e);
    }
  }
}
