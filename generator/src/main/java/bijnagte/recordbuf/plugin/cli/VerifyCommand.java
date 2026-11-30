package bijnagte.recordbuf.plugin.cli;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import picocli.CommandLine.Command;

/**
 * Runs everything {@code generate} does up to writing: protoc parse and link, the generator's
 * model, option and bridge validation, and rendering. It skips the formatting pass and writes
 * nothing.
 *
 * <p>Trade-offs: formatting cannot fail on user input, so skipping it loses nothing a user could
 * fix, but it also means a generator bug that emits unparsable Java would not show here. The
 * generator fails fast, so only the first generation error is reported.
 */
@Command(
    name = "verify",
    mixinStandardHelpOptions = true,
    description = "Checks .proto files all the way through generation without writing anything.")
final class VerifyCommand extends ProtoCommand {

  @Override
  CodeGenerator generator() {
    return new CodeGenerator(Formatter.IDENTITY);
  }

  @Override
  int onSuccess(CodeGeneratorResponse response, ProtoInputs inputs) {
    spec.commandLine()
        .getOut()
        .println(
            "Verified "
                + inputs.files().size()
                + " .proto files ("
                + response.getFileCount()
                + " files would be generated)");
    return 0;
  }
}
