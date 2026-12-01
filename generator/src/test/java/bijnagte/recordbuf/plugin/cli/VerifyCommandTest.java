package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.cli.CliHarness.Result;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifyCommandTest {

  @Test
  void aValidDirectoryExitsZeroAndWritesNothing(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    List<String> before = CliHarness.relativeFiles(tmp);

    Result r = CliHarness.run("verify", protos.toString());

    assertEquals(0, r.exit(), r.err());
    assertEquals(before, CliHarness.relativeFiles(tmp), "verify must not write anything");
    assertTrue(r.out().contains("1"), r.out());
  }

  @Test
  void acceptsTheSameFlagsAsGenerate(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Result r =
        CliHarness.run(
            "verify",
            protos.toString(),
            "--graphql",
            "--jsonschema",
            "--avro=false",
            "--package-suffix=rec",
            "--opt",
            "avro=off");
    assertEquals(0, r.exit(), r.err());
  }

  @Test
  void rejectsAnUnknownParameterNamingItAndTheKnownOnes(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));

    Result r = CliHarness.run("verify", protos.toString(), "--opt", "unknown_key=1");

    assertEquals(1, r.exit(), r.err());
    assertTrue(r.err().contains("unknown plugin parameter \"unknown_key\""), r.err());
    assertTrue(r.err().contains("known parameters are ["), r.err());
  }

  @Test
  void failsWhereGenerateFailsWithTheSameMessage(@TempDir Path tmp) throws IOException {
    Path good = CliHarness.orderProtos(tmp.resolve("good"));
    CliHarness.write(tmp.resolve("bad/bad.proto"), "syntax = \"proto3\";\nmessage {\n");
    CliHarness.write(
        tmp.resolve("missing/a.proto"), "syntax = \"proto3\";\nimport \"nope.proto\";\n");
    List<List<String>> failing =
        List.of(
            List.of(good.toString(), "--jsonschema", "--jsonschema-version=bogus"),
            List.of(tmp.resolve("bad").toString()),
            List.of(tmp.resolve("missing").toString()));

    for (List<String> args : failing) {
      List<String> gen = new ArrayList<>(List.of("generate"));
      gen.addAll(args);
      gen.addAll(List.of("--out", tmp.resolve("out").toString()));
      List<String> ver = new ArrayList<>(List.of("verify"));
      ver.addAll(args);

      Result g = CliHarness.run(gen.toArray(String[]::new));
      Result v = CliHarness.run(ver.toArray(String[]::new));

      assertEquals(1, g.exit(), g.err());
      assertEquals(1, v.exit(), v.err());
      assertEquals(g.err(), v.err(), "same diagnostics for " + args);
    }
  }

  @Test
  void theDefaultGeneratorStillFormatsAndTheSeamSkipsIt(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    CodeGeneratorRequest request =
        new RequestBuilder(
                HostProtoc.path(),
                new ProtocCache(
                        tmp.resolve("cache"),
                        ProtocCache.classpath(),
                        Platform.current().orElseThrow())
                    .includeDir())
            .build(ProtoInputs.discover(List.of(protos), List.of()), "");

    CodeGeneratorResponse formatted = new CodeGenerator().generate(request);
    CodeGeneratorResponse raw = new CodeGenerator(Formatter.IDENTITY).generate(request);

    assertEquals(
        formatted.getFileList().stream().map(CodeGeneratorResponse.File::getName).toList(),
        raw.getFileList().stream().map(CodeGeneratorResponse.File::getName).toList(),
        "the same files are produced either way");
    assertTrue(
        !formatted.getFileList().equals(raw.getFileList()),
        "only the formatting differs, so skipping the formatter changes the content");
  }
}
