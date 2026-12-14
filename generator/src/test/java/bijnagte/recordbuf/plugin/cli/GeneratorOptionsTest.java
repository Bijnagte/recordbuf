package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Parameters;

class GeneratorOptionsTest {

  /** A throwaway command that carries the mixin plus positional paths, like the real ones. */
  @Command(name = "t")
  static final class Probe implements Runnable {
    @Mixin GeneratorOptions options = new GeneratorOptions();
    @Parameters List<String> paths = List.of();

    @Override
    public void run() {}
  }

  private record Parsed(int exit, Probe probe, String err) {}

  private static Parsed parse(String... args) {
    Probe probe = new Probe();
    StringWriter err = new StringWriter();
    CommandLine cmd = new CommandLine(probe);
    cmd.setErr(new PrintWriter(err, true));
    int exit = cmd.execute(args);
    return new Parsed(exit, probe, err.toString());
  }

  @Test
  void nothingGivenMeansNoParameter() {
    assertEquals("", parse().probe().options.toParameter());
  }

  @Test
  void bareFlagsTurnTheBridgeOnInAStableOrder() {
    Parsed p = parse("--jsonschema", "--graphql");
    assertEquals("graphql=on,jsonschema=on", p.probe().options.toParameter());
  }

  @Test
  void aBareFlagDoesNotSwallowTheFollowingPath() {
    Parsed p = parse("--graphql", "protos/");
    assertEquals(0, p.exit(), p.err());
    assertEquals("graphql=on", p.probe().options.toParameter());
    assertEquals(List.of("protos/"), p.probe().paths);
  }

  @Test
  void anExplicitFalseIsOffAndAnAbsentFlagIsOmitted() {
    Parsed p = parse("--graphql=false", "--avro=true");
    assertEquals("avro=on,graphql=off", p.probe().options.toParameter());
  }

  @Test
  void grpcIsTriState() {
    assertEquals("grpc=off", parse("--grpc=false").probe().options.toParameter());
    assertEquals("grpc=on", parse("--grpc").probe().options.toParameter());
    assertEquals("", parse().probe().options.toParameter());
  }

  @Test
  void nativeImageIsTriState() {
    assertEquals("native_image=on", parse("--native-image").probe().options.toParameter());
    assertEquals("native_image=off", parse("--native-image=false").probe().options.toParameter());
    assertEquals("", parse().probe().options.toParameter());
  }

  @Test
  void avroNativeIsTriState() {
    assertEquals("avro_native=on", parse("--avro-native").probe().options.toParameter());
    assertEquals("avro_native=off", parse("--avro-native=false").probe().options.toParameter());
    assertEquals("", parse().probe().options.toParameter());
  }

  @Test
  void micronautSerdeIsTriState() {
    assertEquals("micronaut_serde=on", parse("--micronaut-serde").probe().options.toParameter());
    assertEquals(
        "micronaut_serde=off", parse("--micronaut-serde=false").probe().options.toParameter());
    assertEquals("", parse().probe().options.toParameter());
  }

  @Test
  void valueOptionsAreCarriedThrough() {
    Parsed p =
        parse(
            "--package-suffix=rec",
            "--jsonschema-version=2020-12",
            "--graphql-plain-types=Instant+UUID",
            "--avro-logical-types=false");
    assertEquals(
        "avro_logical_types=off,graphql_plain_types=Instant+UUID,jsonschema_version=2020-12,package_suffix=rec",
        p.probe().options.toParameter());
  }

  @Test
  void optPassesThroughAndWinsOverANamedFlag() {
    Parsed p = parse("--graphql", "--opt", "graphql=off", "--opt", "future_key=7");
    assertEquals("graphql=off,future_key=7", p.probe().options.toParameter());
  }

  @Test
  void optWithoutAnEqualsSignIsAUsageError() {
    Parsed p = parse("--opt", "oops");
    assertEquals(2, p.exit());
    assertTrue(p.err().contains("oops"), p.err());
  }

  @Test
  void theAssembledStringRoundTripsThroughTheGeneratorsOwnParser() {
    Parsed p = parse("--graphql=false", "--jsonschema", "--package-suffix=rec");
    BridgeContext ctx = BridgeContext.parse(p.probe().options.toParameter());
    assertEquals("off", ctx.raw("graphql"));
    assertEquals("on", ctx.raw("jsonschema"));
    assertEquals("rec", ctx.raw("package_suffix"));
  }
}
