package bijnagte.recordbuf.maven;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The main class of the forked generator JVM: runs the generator's embedded entry point with the
 * command line it is given and exits with its code.
 *
 * <p>The forked JVM has this plugin's jar and the generator's classpath, so the entry point is
 * found by name and the plugin never compiles against the generator. Exit code 3 means the entry
 * point is missing.
 */
public final class ForkMain {
  /** The exit code when the generator has no embedded entry point. */
  static final int NO_ENTRY_POINT = 3;

  private ForkMain() {}

  /**
   * Runs the generator and exits.
   *
   * @param args the {@code generate} command line
   */
  public static void main(String[] args) {
    // UTF-8, which is how the plugin reads the output back.
    System.exit(
        run(
            args,
            new PrintWriter(System.out, true, StandardCharsets.UTF_8),
            new PrintWriter(System.err, true, StandardCharsets.UTF_8)));
  }

  /** Runs the entry point; returns its exit code, or {@link #NO_ENTRY_POINT}. */
  static int run(String[] args, PrintWriter out, PrintWriter err) {
    MethodHandle run;
    try {
      Class<?> embedded =
          Class.forName(
              GeneratorLauncher.ENTRY_POINT_CLASS, true, ForkMain.class.getClassLoader());
      run =
          MethodHandles.publicLookup()
              .findStatic(
                  embedded,
                  "run",
                  MethodType.methodType(
                      int.class, String[].class, PrintWriter.class, PrintWriter.class));
    } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
      err.println(
          "recordbuf: the generator has no embedded entry point ("
              + GeneratorLauncher.ENTRY_POINT_CLASS
              + ".run): "
              + e);
      err.flush();
      return NO_ENTRY_POINT;
    }
    try {
      int exit = (int) run.invokeExact(args, out, err);
      out.flush();
      err.flush();
      return exit;
    } catch (Error | RuntimeException e) {
      throw e;
    } catch (Throwable e) {
      err.println("recordbuf: the generator failed: " + e);
      err.flush();
      return 1;
    }
  }
}
