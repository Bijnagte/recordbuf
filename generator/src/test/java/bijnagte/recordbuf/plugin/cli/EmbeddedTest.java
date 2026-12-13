package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmbeddedTest {

  private record Run(int exit, String out, String err) {}

  private static Run run(String... args) {
    StringWriter out = new StringWriter();
    StringWriter err = new StringWriter();
    int exit = Embedded.run(args, new PrintWriter(out), new PrintWriter(err));
    return new Run(exit, out.toString(), err.toString());
  }

  private static String[] generate(Path protos, Path out) {
    return new String[] {
      "generate", protos.toString(), "--out", out.toString(), "--protoc=" + HostProtoc.path()
    };
  }

  @Test
  void returnsZeroAndWritesTheSummaryToOut(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path out = tmp.resolve("out");

    Run r = run(generate(protos, out));

    assertEquals(0, r.exit(), r.err());
    assertTrue(r.out().contains("Generated"), r.out());
    assertEquals("", r.err());
    assertTrue(CliHarness.relativeFiles(out).stream().anyMatch(f -> f.endsWith("Order.java")));
  }

  @Test
  void aProtocErrorReturnsOneAndWritesItToErr(@TempDir Path tmp) throws IOException {
    CliHarness.write(tmp.resolve("p/bad.proto"), "syntax = \"proto3\";\nmessage {\n");

    Run r = run(generate(tmp.resolve("p"), tmp.resolve("o")));

    assertEquals(1, r.exit());
    assertTrue(r.err().contains("bad.proto"), r.err());
    assertEquals("", r.out());
  }

  @Test
  void aUsageErrorReturnsTwo() {
    Run r = run("generate");
    assertEquals(2, r.exit());
    assertFalse(r.err().isEmpty());
  }

  @Test
  void twoRunsInOneJvmAreIndependent(@TempDir Path tmp) throws IOException {
    Path protos = CliHarness.orderProtos(tmp.resolve("protos"));
    Path plainOut = tmp.resolve("plain");
    Path graphqlOut = tmp.resolve("graphql");
    String[] graphql = generate(protos, graphqlOut);
    graphql =
        List.of(graphql[0], graphql[1], graphql[2], graphql[3], graphql[4], "--graphql")
            .toArray(String[]::new);

    Run first = run(graphql);
    Run second = run(generate(protos, plainOut));
    Run third = run(generate(tmp.resolve("missing"), tmp.resolve("o")));

    assertEquals(0, first.exit(), first.err());
    assertEquals(0, second.exit(), second.err());
    assertEquals(2, third.exit());
    assertTrue(
        CliHarness.relativeFiles(graphqlOut).stream().anyMatch(f -> f.endsWith(".graphqls")));
    assertTrue(
        CliHarness.relativeFiles(plainOut).stream().noneMatch(f -> f.endsWith(".graphqls")),
        "an option of the first run does not leak into the second");
    assertFalse(second.out().contains(graphqlOut.toString()), second.out());
    assertTrue(third.err().contains("missing"), third.err());
    assertEquals("", third.out());
  }

  @Test
  void isCallableReflectivelyWithTheDocumentedSignature() throws ReflectiveOperationException {
    Class<?> type = Class.forName("bijnagte.recordbuf.plugin.cli.Embedded");
    MethodHandle run =
        MethodHandles.publicLookup()
            .findStatic(
                type,
                "run",
                MethodType.methodType(
                    int.class, String[].class, PrintWriter.class, PrintWriter.class));
    StringWriter out = new StringWriter();
    try {
      int exit =
          (int) run.invoke(new String[] {"--version"}, new PrintWriter(out), new PrintWriter(out));
      assertEquals(0, exit);
    } catch (Throwable t) {
      throw new AssertionError(t);
    }
    assertTrue(out.toString().startsWith("protoc-gen-recordbuf "), out.toString());
  }
}
