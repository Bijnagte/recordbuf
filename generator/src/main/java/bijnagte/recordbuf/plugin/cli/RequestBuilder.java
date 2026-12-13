package bijnagte.recordbuf.plugin.cli;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Runs protoc for descriptors and assembles the {@link CodeGeneratorRequest} protoc would have sent
 * the plugin: the files to generate, every file in dependency order, and the plugin parameter.
 */
final class RequestBuilder {

  private static final String OPTIONS_FILE = "recordbuf_options.proto";

  private static final Pattern OPTIONS_IMPORT =
      Pattern.compile(
          "^\\s*import\\s+(?:public\\s+|weak\\s+)?[\"']" + Pattern.quote(OPTIONS_FILE) + "[\"']",
          Pattern.MULTILINE);

  private final Path protoc;
  private final Path includeDir;

  RequestBuilder(Path protoc, Path includeDir) {
    this.protoc = protoc;
    this.includeDir = includeDir;
  }

  /**
   * @throws ProtocFailedException when protoc rejects the input
   */
  CodeGeneratorRequest build(ProtoInputs inputs, String parameter) throws IOException {
    return build(inputs, parameter, Optional.empty());
  }

  /**
   * Builds the request and, when {@code protobufJavaOut} is given, has the same protoc run also
   * write protobuf-java's classes for the inputs there (protoc's {@code --java_out}).
   *
   * <p>The generated references name {@code recordbuf.RecordbufOptions} when an input imports the
   * options proto, so that file is added to the {@code --java_out} run as an extra protoc input. It
   * is not added to {@code file_to_generate}: the recordbuf response never contains a file for it.
   *
   * @throws ProtocFailedException when protoc rejects the input
   */
  CodeGeneratorRequest build(ProtoInputs inputs, String parameter, Optional<Path> protobufJavaOut)
      throws IOException {
    Path out = Files.createTempFile("recordbuf-descriptors", ".pb");
    try {
      run(inputs, out, protobufJavaOut);
      FileDescriptorSet set = FileDescriptorSet.parseFrom(Files.readAllBytes(out));
      Set<String> generated = new HashSet<>(inputs.files());
      CodeGeneratorRequest.Builder req =
          CodeGeneratorRequest.newBuilder().addAllFileToGenerate(inputs.files());
      if (!parameter.isEmpty()) {
        req.setParameter(parameter);
      }
      for (FileDescriptorProto f : set.getFileList()) {
        // protoc sends source info (the comments) only for the files it asks the plugin to
        // generate.
        req.addProtoFile(
            generated.contains(f.getName()) ? f : f.toBuilder().clearSourceCodeInfo().build());
      }
      return req.build();
    } finally {
      Files.deleteIfExists(out);
    }
  }

  /** Whether any input names the options proto in an {@code import} statement. */
  private static boolean importsOptionsProto(ProtoInputs inputs) throws IOException {
    for (String name : inputs.files()) {
      for (Path root : inputs.roots()) {
        Path file = root.resolve(name);
        if (Files.isRegularFile(file)
            && OPTIONS_IMPORT
                .matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8))
                .find()) {
          return true;
        }
      }
    }
    return false;
  }

  private void run(ProtoInputs inputs, Path out, Optional<Path> protobufJavaOut)
      throws IOException {
    List<String> cmd = new ArrayList<>();
    cmd.add(protoc.toString());
    cmd.add("--descriptor_set_out=" + out);
    cmd.add("--include_imports");
    cmd.add("--include_source_info");
    for (Path root : inputs.roots()) {
      cmd.add("-I" + root);
    }
    cmd.add("-I" + includeDir);
    cmd.addAll(inputs.files());
    if (protobufJavaOut.isPresent()) {
      Files.createDirectories(protobufJavaOut.get());
      cmd.add("--java_out=" + protobufJavaOut.get());
      if (importsOptionsProto(inputs) && !inputs.files().contains(OPTIONS_FILE)) {
        cmd.add(OPTIONS_FILE);
      }
    }

    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
    String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    try {
      if (!p.waitFor(5, TimeUnit.MINUTES)) {
        p.destroyForcibly();
        throw new ProtocFailedException("protoc did not finish within 5 minutes");
      }
    } catch (InterruptedException e) {
      p.destroyForcibly();
      Thread.currentThread().interrupt();
      throw new ProtocFailedException("interrupted while waiting for protoc");
    }
    if (p.exitValue() != 0) {
      throw new ProtocFailedException(output.strip());
    }
  }
}
