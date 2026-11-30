package bijnagte.recordbuf.plugin.cli;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * Extracts the protoc binary and the include files bundled in the fat jar to a cache directory.
 *
 * <p>The binary lives at {@code <root>/<protoc version>-<platform>/protoc}: protoc only changes
 * with its version, so the version in the path is the whole key. The include directory is
 * content-addressed instead ({@code include-<hash>}), because {@code recordbuf_options.proto} can
 * change between recordbuf releases while protoc's version stays put. Both are written to a
 * temporary name and moved into place, so concurrent runs never see a partial file.
 */
final class ProtocCache {

  /** Where bundled files are read from; the classpath in production, a map in tests. */
  @FunctionalInterface
  interface Resources {
    /** Opens a resource by classpath path, or returns null when it is not bundled. */
    @Nullable InputStream open(String path) throws IOException;
  }

  /** The well-known types protoc does not bundle in its bare executable. */
  private static final List<String> WELL_KNOWN =
      List.of(
          "any",
          "api",
          "descriptor",
          "duration",
          "empty",
          "field_mask",
          "java_features",
          "source_context",
          "struct",
          "timestamp",
          "type",
          "wrappers");

  private static final String OPTIONS_PROTO = "recordbuf_options.proto";

  private final Path root;
  private final Resources resources;
  private final Platform platform;

  ProtocCache(Path root, Resources resources, Platform platform) {
    this.root = root;
    this.resources = resources;
    this.platform = platform;
  }

  /** The classpath-backed source used by the real CLI. */
  static Resources classpath() {
    return path -> ProtocCache.class.getClassLoader().getResourceAsStream(path);
  }

  /** The per-user cache directory for recordbuf, following each operating system's convention. */
  static Path userCacheRoot(String osName, Map<String, String> env, String userHome) {
    String os = osName.toLowerCase(Locale.ROOT);
    if (os.contains("mac") || os.contains("darwin")) {
      return Path.of(userHome, "Library", "Caches", "recordbuf");
    }
    if (os.contains("windows")) {
      String local = env.get("LOCALAPPDATA");
      Path base =
          local != null && !local.isBlank()
              ? Path.of(local)
              : Path.of(userHome, "AppData", "Local");
      return base.resolve("recordbuf").resolve("cache");
    }
    String xdg = env.get("XDG_CACHE_HOME");
    Path base = xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(userHome, ".cache");
    return base.resolve("recordbuf");
  }

  /**
   * Extracts (or reuses) the bundled protoc for this platform.
   *
   * @return the executable, or empty when this jar bundles none (a plain jar, or an unsupported
   *     platform)
   * @throws IOException when the cache directory cannot be written
   */
  Optional<Path> bundledProtoc() throws IOException {
    String version;
    try (InputStream in = resources.open("protoc/VERSION")) {
      if (in == null) {
        return Optional.empty();
      }
      version = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
    }
    String resource = "protoc/" + platform.dir() + "/" + platform.exeName();
    Path dir = root.resolve(version + "-" + platform.dir());
    Path target = dir.resolve(platform.exeName());
    if (Files.isExecutable(target)) {
      return Optional.of(target);
    }
    try (InputStream in = resources.open(resource)) {
      if (in == null) {
        return Optional.empty();
      }
      Files.createDirectories(dir);
      Path tmp = Files.createTempFile(dir, "protoc", ".tmp");
      try {
        Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        // setExecutable reports failure by return value; a file that cannot be made executable is
        // caught when the locator probes it, which moves on to the next candidate.
        if (!tmp.toFile().setExecutable(true, false)) {
          // No POSIX permission support (Windows): the .exe suffix is what makes it runnable.
          tmp.toFile().setExecutable(true);
        }
        moveIntoPlace(tmp, target);
      } finally {
        Files.deleteIfExists(tmp);
      }
    }
    return Optional.of(target);
  }

  /**
   * Extracts (or reuses) the include directory: the well-known types and recordbuf's options proto.
   */
  Path includeDir() throws IOException {
    Map<String, byte[]> files = new TreeMap<>();
    for (String name : WELL_KNOWN) {
      String path = "google/protobuf/" + name + ".proto";
      try (InputStream in = resources.open(path)) {
        if (in != null) {
          files.put(path, in.readAllBytes());
        }
      }
    }
    try (InputStream in = resources.open(OPTIONS_PROTO)) {
      if (in != null) {
        files.put(OPTIONS_PROTO, in.readAllBytes());
      }
    }
    MessageDigest sha;
    try {
      sha = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    files.forEach((name, bytes) -> {
      sha.update(name.getBytes(StandardCharsets.UTF_8));
      sha.update((byte) 0);
      sha.update(bytes);
    });
    Path dir = root.resolve("include-" + HexFormat.of().formatHex(sha.digest(), 0, 6));
    if (Files.isDirectory(dir)) {
      return dir;
    }
    Files.createDirectories(root);
    Path tmp = Files.createTempDirectory(root, "include");
    try {
      for (var e : files.entrySet()) {
        Path out = tmp.resolve(e.getKey());
        Files.createDirectories(out.getParent());
        Files.write(out, e.getValue());
      }
      try {
        Files.move(tmp, dir, StandardCopyOption.ATOMIC_MOVE);
      } catch (FileAlreadyExistsException | DirectoryNotEmptyException lost) {
        // Another run finished first with identical content.
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(tmp, dir);
      } catch (FileSystemException lost) {
        if (!Files.isDirectory(dir)) {
          throw lost;
        }
      }
    } finally {
      deleteTree(tmp);
    }
    return dir;
  }

  private static void moveIntoPlace(Path tmp, Path target) throws IOException {
    try {
      Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    } catch (FileSystemException e) {
      // Windows cannot replace a binary another process is running; if it is already in place
      // and runnable, that run won the race and the content is identical.
      if (!Files.isExecutable(target)) {
        throw e;
      }
    }
  }

  private static void deleteTree(Path dir) throws IOException {
    if (!Files.exists(dir)) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
        Files.deleteIfExists(p);
      }
    }
  }
}
