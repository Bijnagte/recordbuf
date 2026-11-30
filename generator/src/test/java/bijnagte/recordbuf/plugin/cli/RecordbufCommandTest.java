package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

/** The command tree: help, version and usage errors. */
class RecordbufCommandTest {

  private record Result(int exit, String out, String err) {}

  private static Result run(String... args) {
    StringWriter out = new StringWriter();
    StringWriter err = new StringWriter();
    CommandLine cmd = RecordbufCommand.commandLine();
    cmd.setOut(new PrintWriter(out, true));
    cmd.setErr(new PrintWriter(err, true));
    int exit = cmd.execute(args);
    return new Result(exit, out.toString(), err.toString());
  }

  @Test
  void helpListsBothCommands() {
    Result r = run("--help");
    assertEquals(0, r.exit());
    assertTrue(r.out().contains("generate"), r.out());
    assertTrue(r.out().contains("verify"), r.out());
  }

  @Test
  void versionPrintsAVersionLine() {
    Result r = run("--version");
    assertEquals(0, r.exit());
    assertTrue(r.out().startsWith("protoc-gen-recordbuf "), r.out());
  }

  @Test
  void unknownSubcommandIsAUsageError() {
    Result r = run("frobnicate");
    assertEquals(2, r.exit());
    assertTrue(r.err().contains("frobnicate"), r.err());
  }
}
