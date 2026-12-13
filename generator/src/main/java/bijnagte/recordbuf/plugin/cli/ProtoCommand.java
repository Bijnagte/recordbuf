package bijnagte.recordbuf.plugin.cli;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * What {@code generate} and {@code verify} share: turn the inputs into a request through protoc,
 * run the generator over it, and report. Subcommands choose the generator (formatting or not) and
 * what to do with a successful response.
 *
 * <p>Exit codes: 0 success; 1 protoc, validation or generation failure; 2 usage error (picocli).
 * Output goes through picocli's writers and diagnostics through SLF4J, never straight to the
 * process streams.
 */
abstract class ProtoCommand implements Callable<Integer> {
  private static final Logger LOG = LoggerFactory.getLogger(ProtoCommand.class);

  @Spec CommandSpec spec;

  @Parameters(
      arity = "1..*",
      paramLabel = "<file|dir>",
      description =
          ".proto files, or directories scanned recursively. A directory is its own include root.")
  List<Path> inputs = new ArrayList<>();

  @Option(
      names = {"-I", "--include"},
      paramLabel = "<dir>",
      description = "Extra include root for resolving imports. Repeatable.")
  List<Path> includes = new ArrayList<>();

  @Option(
      names = "--protoc",
      paramLabel = "<path>",
      description = "Use this protoc instead of the bundled one.")
  Path protoc;

  @Option(
      names = {"-v", "--verbose"},
      description = "Log debug detail to stderr.")
  void setVerbose(boolean verbose) {
    if (verbose) {
      // slf4j-simple reads this when the first logger is created, which has not happened yet.
      System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "debug");
    }
  }

  @Mixin GeneratorOptions options = new GeneratorOptions();

  /**
   * The generator to run: the formatting one for {@code generate}, a cheaper one for {@code
   * verify}.
   */
  abstract CodeGenerator generator();

  /** Where protoc should also write protobuf-java's classes; none unless the command asks. */
  Optional<Path> protobufJavaOut() {
    return Optional.empty();
  }

  /** Handles a successful response; returns the exit code. */
  abstract int onSuccess(CodeGeneratorResponse response, ProtoInputs inputs) throws IOException;

  @Override
  public final Integer call() throws IOException {
    PrintWriter err = spec.commandLine().getErr();
    ProtoInputs in;
    try {
      in = ProtoInputs.discover(inputs, includes);
    } catch (IllegalArgumentException e) {
      throw new ParameterException(spec.commandLine(), e.getMessage(), e);
    }
    CodeGeneratorRequest request;
    try {
      Path exe = ProtocLocator.standard().locate(Optional.ofNullable(protoc));
      request =
          new RequestBuilder(exe, ProtocLocator.standardIncludeDir())
              .build(in, options.toParameter(), protobufJavaOut());
    } catch (ProtocNotFoundException | ProtocFailedException e) {
      err.println(e.getMessage());
      return 1;
    }
    CodeGeneratorResponse response;
    try {
      response = generator().generate(request);
    } catch (RuntimeException e) {
      LOG.debug("generation failed", e);
      err.println("recordbuf: " + e.getMessage());
      return 1;
    }
    if (!response.getError().isEmpty()) {
      err.println("recordbuf: " + response.getError());
      return 1;
    }
    try {
      return onSuccess(response, in);
    } catch (IllegalArgumentException e) {
      err.println("recordbuf: " + e.getMessage());
      return 1;
    }
  }
}
