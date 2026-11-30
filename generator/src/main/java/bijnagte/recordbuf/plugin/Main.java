package bijnagte.recordbuf.plugin;

import bijnagte.recordbuf.plugin.cli.RecordbufCommand;
import java.io.Console;
import java.io.IOException;

/**
 * Entry point for {@code protoc-gen-recordbuf}. It is both the {@code protoc} plugin and a CLI.
 *
 * <p>{@code protoc} runs a plugin with no arguments and the request on stdin, so that case stays
 * the plugin protocol ({@link PluginMain}), byte for byte. Any argument selects the CLI. No
 * arguments on a terminal prints help instead of blocking on stdin.
 *
 * <p>This class deliberately holds no logger: slf4j-simple reads its configuration when the first
 * logger is created, and the CLI's {@code --verbose} has to be able to set it first.
 */
public final class Main {

  /** What the process was started to do. */
  enum Mode {
    /** The protoc plugin protocol on stdin and stdout. */
    PLUGIN,
    /** Print usage and exit. */
    HELP,
    /** Run the command line. */
    CLI
  }

  private Main() {}

  /** Pure mode rule, separate from the process streams so it can be tested. */
  static Mode decide(int argCount, boolean onTerminal) {
    if (argCount > 0) {
      return Mode.CLI;
    }
    return onTerminal ? Mode.HELP : Mode.PLUGIN;
  }

  // Error Prone's SystemConsoleNull says this is never null on JDK 22+, but that only holds when
  // the
  // jdk.console module is in play: a non-interactive process (protoc running the plugin, a pipe)
  // has
  // no console and gets null. The check is the whole point, so the lint is wrong here.
  @SuppressWarnings("SystemConsoleNull")
  private static boolean onTerminal() {
    Console console = System.console();
    return console != null && console.isTerminal();
  }

  public static void main(String[] args) throws IOException {
    switch (decide(args.length, args.length == 0 && onTerminal())) {
      case PLUGIN -> PluginMain.run();
      case HELP -> System.exit(RecordbufCommand.commandLine().execute("--help"));
      case CLI -> System.exit(RecordbufCommand.commandLine().execute(args));
    }
  }
}
