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
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Runs protoc for descriptors and assembles the {@link CodeGeneratorRequest} protoc would have sent
 * the plugin: the files to generate, every file in dependency order, and the plugin parameter.
 */
final class RequestBuilder {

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
    Path out = Files.createTempFile("recordbuf-descriptors", ".pb");
    try {
      run(inputs, out);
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

  private void run(ProtoInputs inputs, Path out) throws IOException {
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
