package bijnagte.recordbuf.plugin.cli;

import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

/** Generates Java sources from .proto files into an output directory. */
@Command(
    name = "generate",
    mixinStandardHelpOptions = true,
    description = "Generates Java sources from .proto files into an output directory.")
final class GenerateCommand implements Callable<Integer> {
  @Override
  public Integer call() {
    return 1;
  }
}
