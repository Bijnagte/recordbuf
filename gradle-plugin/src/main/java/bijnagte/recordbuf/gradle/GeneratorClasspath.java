package bijnagte.recordbuf.gradle;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Prepares the resolved generator classpath for the worker JVM.
 *
 * <p>Gradle reuses a warm worker daemon whose classpath has the same paths, so a generator jar
 * rebuilt at the same path would keep running its old classes. Each entry is therefore copied to a
 * directory named by its content hash: a changed jar gets a new path, and so a new daemon. The copy
 * also keeps the daemon from holding a project's own jar open (on Windows, that blocks a rebuild).
 */
final class GeneratorClasspath {
  /** The generator resource that lists the JVM arguments its worker needs, one per line. */
  static final String JVM_ARGS_RESOURCE = "META-INF/recordbuf/jvm.args";

  private GeneratorClasspath() {}

  /**
   * Copies every classpath entry to {@code <cacheDir>/<sha-256 of its name and content>/<name>},
   * reusing a copy that already exists.
   *
   * @return the copies, in classpath order
   */
  static List<File> copyByContentHash(Collection<File> classpath, Path cacheDir)
      throws IOException {
    List<File> copies = new ArrayList<>();
    for (File entry : classpath) {
      if (!entry.exists()) {
        continue;
      }
      Path source = entry.toPath();
      Path hashDir = cacheDir.resolve(contentHash(source));
      Path copy = hashDir.resolve(source.getFileName().toString());
      if (!Files.exists(copy)) {
        Files.createDirectories(cacheDir);
        // Copy beside the target and move it into place, so a concurrent build never sees half
        // a copy; when another build wins the move, its copy is the same content.
        Path staging = cacheDir.resolve("staging-" + UUID.randomUUID());
        try {
          copyTree(source, staging.resolve(source.getFileName().toString()));
          try {
            Files.move(staging, hashDir, StandardCopyOption.ATOMIC_MOVE);
          } catch (FileSystemException e) {
            // Losing the race surfaces as FileAlreadyExists, DirectoryNotEmpty or, on Windows,
            // AccessDenied; any of them is fine when the winner's copy is there.
            if (!Files.exists(copy)) {
              throw e;
            }
          }
        } finally {
          deleteTree(staging);
        }
      }
      copies.add(copy.toFile());
    }
    return copies;
  }

  /**
   * The JVM arguments the generator's {@value #JVM_ARGS_RESOURCE} resource lists; empty when no
   * classpath entry has it.
   */
  static List<String> jvmArgs(Collection<File> classpath) throws IOException {
    for (File entry : classpath) {
      String text = null;
      if (entry.isDirectory()) {
        Path resource = entry.toPath().resolve(JVM_ARGS_RESOURCE);
        if (Files.isRegularFile(resource)) {
          text = Files.readString(resource, StandardCharsets.UTF_8);
        }
      } else if (entry.isFile()) {
        try (ZipFile zip = new ZipFile(entry)) {
          ZipEntry resource = zip.getEntry(JVM_ARGS_RESOURCE);
          if (resource != null) {
            try (InputStream in = zip.getInputStream(resource)) {
              text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
          }
        }
      }
      if (text != null) {
        return text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
      }
    }
    return List.of();
  }

  /**
   * The hex SHA-256 of an entry's name and its content: a file's bytes, or a directory's relative
   * paths and file contents.
   */
  static String contentHash(Path entry) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is a required JDK algorithm", e);
    }
    digest.update(entry.getFileName().toString().getBytes(StandardCharsets.UTF_8));
    digest.update((byte) 0);
    if (Files.isDirectory(entry)) {
      List<Path> files;
      try (Stream<Path> walk = Files.walk(entry)) {
        files = walk.filter(Files::isRegularFile).sorted().toList();
      }
      for (Path file : files) {
        String relative = entry.relativize(file).toString().replace(File.separatorChar, '/');
        digest.update(relative.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
        digest.update(Files.readAllBytes(file));
      }
    } else {
      digest.update(Files.readAllBytes(entry));
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  private static void copyTree(Path source, Path target) throws IOException {
    if (!Files.isDirectory(source)) {
      Files.createDirectories(target.getParent());
      Files.copy(source, target);
      return;
    }
    try (Stream<Path> walk = Files.walk(source)) {
      for (Path path : (Iterable<Path>) walk::iterator) {
        Path to = target.resolve(source.relativize(path).toString());
        if (Files.isDirectory(path)) {
          Files.createDirectories(to);
        } else {
          Files.copy(path, to);
        }
      }
    }
  }

  private static void deleteTree(Path root) throws IOException {
    if (!Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(path -> {
            try {
              Files.delete(path);
            } catch (IOException e) {
              throw new UncheckedIOException(e);
            }
          });
    }
  }
}
