package bijnagte.recordbuf.plugin.cli;

import java.io.PrintWriter;
import picocli.CommandLine;

/**
 * The in-process entry point for build-tool plugins: runs one CLI command and returns its exit
 * code.
 *
 * <p>This is the stable contract build-tool plugins call reflectively, by class name and the exact
 * signature {@code public static int run(String[], PrintWriter, PrintWriter)}, so a plugin never
 * compiles against the generator and any generator version that has this method works. Keep the
 * signature as it is.
 *
 * <p>The class is logger-free like {@code Main}. It never calls {@link System#exit}, keeps no state
 * between calls and sets no system property, except that {@code --verbose} sets the SLF4J default
 * log level as it does on the command line.
 */
public final class Embedded {
  private Embedded() {}

  /**
   * Runs the command the arguments name, for example {@code generate <protos> --out <dir>}.
   *
   * @param args the command line arguments, as {@code protoc-gen-recordbuf} would receive them
   * @param out receives the command's normal output; flushed before returning
   * @param err receives usage errors and diagnostics; flushed before returning
   * @return 0 on success, 1 on a protoc, validation or generation failure, 2 on a usage error
   */
  public static int run(String[] args, PrintWriter out, PrintWriter err) {
    CommandLine cmd = RecordbufCommand.commandLine();
    cmd.setOut(out);
    cmd.setErr(err);
    try {
      return cmd.execute(args);
    } finally {
      out.flush();
      err.flush();
    }
  }
}
