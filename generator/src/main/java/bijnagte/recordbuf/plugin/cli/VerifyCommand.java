package bijnagte.recordbuf.plugin.cli;

import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

/** Checks .proto files all the way through generation without writing anything. */
@Command(
    name = "verify",
    mixinStandardHelpOptions = true,
    description = "Checks .proto files all the way through generation without writing anything.")
final class VerifyCommand implements Callable<Integer> {
  @Override
  public Integer call() {
    return 1;
  }
}
