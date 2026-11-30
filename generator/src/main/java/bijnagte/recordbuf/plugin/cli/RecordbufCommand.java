package bijnagte.recordbuf.plugin.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

/** The root command: {@code protoc-gen-recordbuf [generate|verify] ...}. */
@Command(
    name = "protoc-gen-recordbuf",
    mixinStandardHelpOptions = true,
    versionProvider = RecordbufCommand.Version.class,
    description = "Generates Java records and protobuf codecs from .proto files.",
    subcommands = {GenerateCommand.class, VerifyCommand.class})
public final class RecordbufCommand implements Runnable {

  @Spec CommandSpec spec;

  /** Reads the version from the jar manifest; {@code dev} outside a jar. */
  static final class Version implements CommandLine.IVersionProvider {
    @Override
    public String[] getVersion() {
      String v = RecordbufCommand.class.getPackage().getImplementationVersion();
      return new String[] {"protoc-gen-recordbuf " + (v == null ? "dev" : v)};
    }
  }

  /** A command line over the root command, for {@code Main} and for tests. */
  public static CommandLine commandLine() {
    return new CommandLine(new RecordbufCommand());
  }

  @Override
  public void run() {
    // No subcommand: show usage, the same as --help.
    spec.commandLine().usage(spec.commandLine().getErr());
  }
}
