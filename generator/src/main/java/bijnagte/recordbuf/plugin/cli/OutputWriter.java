package bijnagte.recordbuf.plugin.cli;

import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Writes a plugin response's files under an output directory, the way protoc does. */
final class OutputWriter {
  private OutputWriter() {}

  /**
   * Writes every file into {@code out}, creating directories and overwriting existing files.
   *
   * <p>All names are checked before the first write: a name that is absolute or leaves {@code out}
   * after normalization would write outside the output directory, so the whole response is refused.
   *
   * @return the number of files written
   * @throws IllegalArgumentException when a file name is unsafe
   */
  static int write(Path out, List<CodeGeneratorResponse.File> files) throws IOException {
    return write(out, Optional.empty(), files);
  }

  /**
   * Writes the {@code .java} files into {@code out} and every other file into {@code resourcesOut};
   * with no {@code resourcesOut}, everything goes into {@code out}.
   *
   * <p>Both directories get the same path-safety check, and every name is checked before the first
   * write to either one.
   *
   * @return the number of files written
   * @throws IllegalArgumentException when a file name is unsafe
   */
  static int write(Path out, Optional<Path> resourcesOut, List<CodeGeneratorResponse.File> files)
      throws IOException {
    Path sourceRoot = out.toAbsolutePath().normalize();
    Optional<Path> resourceRoot = resourcesOut.map(r -> r.toAbsolutePath().normalize());
    List<Path> targets = new ArrayList<>(files.size());
    for (CodeGeneratorResponse.File f : files) {
      Path root = f.getName().endsWith(".java") ? sourceRoot : resourceRoot.orElse(sourceRoot);
      targets.add(resolve(root, f.getName()));
    }
    for (int i = 0; i < files.size(); i++) {
      Path target = targets.get(i);
      Files.createDirectories(target.getParent());
      Files.writeString(target, files.get(i).getContent(), StandardCharsets.UTF_8);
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
