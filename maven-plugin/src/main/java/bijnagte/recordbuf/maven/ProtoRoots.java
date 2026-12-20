package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.maven.plugin.MojoExecutionException;

/** Finds and validates the proto roots of one execution. */
final class ProtoRoots {
  private ProtoRoots() {}

  /**
   * The directories that exist and hold at least one {@code .proto} file, in order.
   *
   * @throws MojoExecutionException when an entry is a regular file: proto sources are directories
   */
  static List<File> protoRoots(Collection<File> sourceDirs)
      throws IOException, MojoExecutionException {
    for (File source : sourceDirs) {
      if (source.isFile()) {
        throw new MojoExecutionException("recordbuf proto sources must be directories: " + source);
      }
    }
    List<File> roots = new ArrayList<>();
    for (File dir : existingDirectories(sourceDirs)) {
      try (Stream<Path> walk = Files.walk(dir.toPath())) {
        if (walk.anyMatch(p -> Files.isRegularFile(p) && p.toString().endsWith(".proto"))) {
          roots.add(dir);
        }
      }
    }
    return roots;
  }

  /**
   * Fails when the proto roots overlap: one root inside another (or the same directory twice), or
   * one relative {@code .proto} path under two roots. The generator collapses nested roots and
   * keeps the first file with a given name, so either case would silently change descriptor names
   * or which file is generated.
   *
   * @throws MojoExecutionException naming the overlapping roots
   */
  static void checkRoots(List<File> sourceRoots, List<File> includeRoots)
      throws IOException, MojoExecutionException {
    List<Path> roots = new ArrayList<>();
    for (File root : sourceRoots) {
      roots.add(root.toPath().toAbsolutePath().normalize());
    }
    for (File root : includeRoots) {
      roots.add(root.toPath().toAbsolutePath().normalize());
    }
    for (int i = 0; i < roots.size(); i++) {
      for (int j = 0; j < roots.size(); j++) {
        if (i != j && roots.get(i).startsWith(roots.get(j))) {
          throw new MojoExecutionException(
              "recordbuf: proto roots must not overlap: "
                  + roots.get(i)
                  + " is inside "
                  + roots.get(j));
        }
      }
    }
    Map<String, Path> seen = new HashMap<>();
    for (Path root : roots) {
      for (String relative : protoFiles(root)) {
        Path first = seen.putIfAbsent(relative, root);
        if (first != null) {
          throw new MojoExecutionException(
              "recordbuf: "
                  + relative
                  + " is in both "
                  + first
                  + " and "
                  + root
                  + "; protoc would use only the first");
        }
      }
    }
  }

  /** The entries of {@code dirs} that are existing directories, in order. */
  static List<File> existingDirectories(Collection<File> dirs) {
    return dirs.stream().filter(File::isDirectory).toList();
  }

  private static List<String> protoFiles(Path root) throws IOException {
    try (Stream<Path> walk = Files.walk(root)) {
      return walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".proto"))
          .map(p -> root.relativize(p).toString().replace(File.separatorChar, '/'))
          .sorted()
          .toList();
    }
  }
}
