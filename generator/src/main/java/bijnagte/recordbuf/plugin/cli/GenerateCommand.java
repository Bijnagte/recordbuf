package bijnagte.recordbuf.plugin.cli;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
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

  @Option(
      names = "--resources-out",
      paramLabel = "<dir>",
      description =
          "Write every generated file that is not a .java file (.graphqls, .schema.json,"
              + " META-INF/native-image/**) here instead of into --out (created if missing).")
  Path resourcesOut;

  @Option(
      names = "--protobuf-java-out",
      paramLabel = "<dir>",
      description =
          "Also write protobuf-java's classes for the inputs here (protoc's --java_out), including"
              + " recordbuf.RecordbufOptions when an input imports recordbuf_options.proto"
              + " (created if missing).")
  Path protobufJavaOut;

  @Override
  Optional<Path> protobufJavaOut() {
    return Optional.ofNullable(protobufJavaOut);
  }

  @Override
  CodeGenerator generator() {
    return new CodeGenerator();
  }

  @Override
  int onSuccess(CodeGeneratorResponse response, ProtoInputs inputs) throws IOException {
    int written =
        OutputWriter.write(out, Optional.ofNullable(resourcesOut), response.getFileList());
    String into = " into " + out;
    if (resourcesOut != null) {
      into += " (sources) and " + resourcesOut + " (resources)";
    }
    if (protobufJavaOut != null) {
      into += "; protobuf-java classes into " + protobufJavaOut;
    }
    spec.commandLine()
        .getOut()
        .println(
            "Generated "
                + written
                + " files from "
                + inputs.files().size()
                + " .proto files"
                + into);
    return 0;
  }
}
