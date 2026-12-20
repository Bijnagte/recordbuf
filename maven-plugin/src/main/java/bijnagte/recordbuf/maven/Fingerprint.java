package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * A hash of everything a generation run reads, so a build can skip a run whose inputs did not
 * change: the command (which holds the settings and the output directories), the content of every
 * {@code .proto} under the proto and include roots, and the identity of the tools that run (their
 * paths, sizes and modification times).
 */
final class Fingerprint {
  private final MessageDigest digest;

  Fingerprint() {
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is a required JDK algorithm", e);
    }
  }

  /** Adds the strings in order. */
  Fingerprint strings(List<String> values) {
    for (String value : values) {
      text(value);
    }
    return this;
  }

  /** Adds the relative path and content of every {@code .proto} under each root, in order. */
  Fingerprint protos(List<File> roots) throws IOException {
    for (File root : roots) {
      Path base = root.toPath().toAbsolutePath().normalize();
      List<Path> files;
      try (Stream<Path> walk = Files.walk(base)) {
        files =
            new ArrayList<>(
                walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".proto"))
                    .sorted()
                    .toList());
      }
      text(base.toString());
      for (Path file : files) {
        text(base.relativize(file).toString().replace(File.separatorChar, '/'));
        digest.update(Files.readAllBytes(file));
        digest.update((byte) 0);
      }
    }
    return this;
  }

  /** Adds the path, size and modification time of each file: a tool that was rebuilt changes. */
  Fingerprint tools(List<File> files) {
    for (File file : files) {
      text(file.getAbsolutePath());
      text(Long.toString(file.length()));
      text(Long.toString(file.lastModified()));
    }
    return this;
  }

  /** The hex hash. */
  String hash() {
    return HexFormat.of().formatHex(digest.digest());
  }

  private void text(String value) {
    digest.update(value.getBytes(StandardCharsets.UTF_8));
    digest.update((byte) 0);
  }
}
