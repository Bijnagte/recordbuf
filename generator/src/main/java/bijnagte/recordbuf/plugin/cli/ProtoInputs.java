package bijnagte.recordbuf.plugin.cli;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The {@code .proto} files to generate and the include roots protoc needs to name them.
 *
 * <p>An input directory is scanned recursively and is its own root. A file under a root is named
 * relative to it; a loose file makes its parent directory a root. A root that lies inside another
 * collapses into the outer one, so a file never has two names.
 *
 * @param roots absolute, normalized include roots, in the order protoc should search them
 * @param files proto file names relative to a root, with {@code /} separators
 */
record ProtoInputs(List<Path> roots, List<String> files) {

  /**
   * @param inputs the files and directories to generate
   * @param includeRoots extra roots from {@code -I}
   * @throws IllegalArgumentException when an input is missing, is not a {@code .proto}, or a
   *     directory holds none
   */
  static ProtoInputs discover(List<Path> inputs, List<Path> includeRoots) throws IOException {
    if (inputs.isEmpty()) {
      throw new IllegalArgumentException("No inputs: give at least one .proto file or directory.");
    }
    List<Path> candidateRoots = new ArrayList<>();
    for (Path r : includeRoots) {
      candidateRoots.add(r.toAbsolutePath().normalize());
    }
    List<Path> dirs = new ArrayList<>();
    List<Path> loose = new ArrayList<>();
    for (Path in : inputs) {
      Path abs = in.toAbsolutePath().normalize();
      if (Files.isDirectory(abs)) {
        dirs.add(abs);
        candidateRoots.add(abs);
      } else if (Files.isRegularFile(abs)) {
        if (!abs.getFileName().toString().endsWith(".proto")) {
          throw new IllegalArgumentException("Not a .proto file: " + in);
        }
        loose.add(abs);
      } else {
        throw new IllegalArgumentException("No such file or directory: " + in);
      }
    }
    // A loose file outside every root brings its own parent along.
    for (Path f : loose) {
      if (candidateRoots.stream().noneMatch(f::startsWith)) {
        candidateRoots.add(f.getParent());
      }
    }
    List<Path> roots = collapse(candidateRoots);

    Set<String> names = new LinkedHashSet<>();
    for (Path dir : dirs) {
      List<Path> found;
      try (Stream<Path> walk = Files.walk(dir)) {
        found =
            walk.filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().endsWith(".proto"))
                .sorted()
                .toList();
      }
      if (found.isEmpty()) {
        throw new IllegalArgumentException("No .proto files under " + dir);
      }
      for (Path p : found) {
        names.add(nameIn(roots, p));
      }
    }
    for (Path f : loose) {
      names.add(nameIn(roots, f));
    }
    return new ProtoInputs(roots, List.copyOf(names));
  }

  private static List<Path> collapse(List<Path> candidates) {
    List<Path> distinct = new ArrayList<>(new LinkedHashSet<>(candidates));
    List<Path> kept = new ArrayList<>();
    for (Path p : distinct) {
      boolean inside = distinct.stream().anyMatch(o -> !o.equals(p) && p.startsWith(o));
      if (!inside) {
        kept.add(p);
      }
    }
    return kept;
  }

  private static String nameIn(List<Path> roots, Path file) {
    for (Path root : roots) {
      if (file.startsWith(root)) {
        return root.relativize(file).toString().replace(File.separatorChar, '/');
      }
    }
    throw new IllegalStateException("no root for " + file);
  }
}
