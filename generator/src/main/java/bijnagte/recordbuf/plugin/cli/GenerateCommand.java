package bijnagte.recordbuf.plugin.cli;

import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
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
          "Write protobuf-java's classes for the inputs here (protoc's --java_out) instead of into"
              + " --out, including recordbuf.RecordbufOptions when an input imports"
              + " recordbuf_options.proto (created if missing). A location only: whether"
              + " protobuf-java classes are written at all is decided by --proto-mode.")
  Path protobufJavaOut;

  @Override
  Optional<Path> protobufJavaOut() {
    if (out == null) {
      return Optional.empty();
    }
    try {
      // Derive from the assembled parameter, so --opt proto_mode=... wins over --proto-mode
      // exactly as it does for the generator itself. The mode alone decides whether
      // protobuf-java classes are generated: direct writes none, even when --protobuf-java-out
      // is given explicitly.
      if (PluginParameters.parse(options.toParameter()).protoMode()
          == PluginParameters.ProtoMode.DIRECT) {
        return Optional.empty();
      }
      return protobufJavaOut != null ? Optional.of(protobufJavaOut) : Optional.of(out);
    } catch (IllegalStateException e) {
      // An invalid proto_mode is reported by the generator below; do not pre-empt it here.
      return Optional.empty();
    }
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
    Optional<Path> effectiveProtobufJavaOut = protobufJavaOut();
    if (effectiveProtobufJavaOut.isPresent()) {
      into += "; protobuf-java classes into " + effectiveProtobufJavaOut.get();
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
