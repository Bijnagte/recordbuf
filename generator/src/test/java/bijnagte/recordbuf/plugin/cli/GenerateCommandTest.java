package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.CliHarness.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
}
