package bijnagte.recordbuf.plugin.cli;

import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Writes a plugin response's files under an output directory, the way protoc does. */
final class OutputWriter {
  private OutputWriter() {}

  /**
   * Writes every file, creating directories and overwriting existing files.
   *
   * <p>All names are checked before the first write: a name that is absolute or leaves {@code out}
   * after normalization would write outside the output directory, so the whole response is refused.
   *
   * @return the number of files written
   * @throws IllegalArgumentException when a file name is unsafe
   */
  static int write(Path out, List<CodeGeneratorResponse.File> files) throws IOException {
    Path root = out.toAbsolutePath().normalize();
    for (CodeGeneratorResponse.File f : files) {
      resolve(root, f.getName());
    }
    for (CodeGeneratorResponse.File f : files) {
      Path target = resolve(root, f.getName());
      Files.createDirectories(target.getParent());
      Files.writeString(target, f.getContent(), StandardCharsets.UTF_8);
    }
    return files.size();
  }

  private static Path resolve(Path root, String name) {
    if (name.isEmpty() || Path.of(name).isAbsolute() || name.startsWith("/")) {
      throw new IllegalArgumentException("Refusing to write outside the output directory: " + name);
    }
    Path target = root.resolve(name).normalize();
    if (!target.startsWith(root) || target.equals(root)) {
      throw new IllegalArgumentException("Refusing to write outside the output directory: " + name);
    }
    return target;
  }
}
