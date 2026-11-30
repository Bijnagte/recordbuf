package bijnagte.recordbuf.plugin.cli;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.file.Path;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * Generates the same files protoc's {@code --recordbuf_out} would, into {@code --out}. Existing
 * files are overwritten, as protoc does.
 */
@Command(
    name = "generate",
    mixinStandardHelpOptions = true,
    description = "Generates Java sources from .proto files into an output directory.")
final class GenerateCommand extends ProtoCommand {

  @Option(
      names = {"-o", "--out"},
      required = true,
      paramLabel = "<dir>",
      description = "Directory to write the generated sources into (created if missing).")
  Path out;

  @Override
  CodeGenerator generator() {
    return new CodeGenerator();
  }

  @Override
  int onSuccess(CodeGeneratorResponse response, ProtoInputs inputs) throws IOException {
    int written = OutputWriter.write(out, response.getFileList());
    spec.commandLine()
        .getOut()
        .println(
            "Generated "
                + written
                + " files from "
                + inputs.files().size()
                + " .proto files into "
                + out);
    return 0;
  }
}
