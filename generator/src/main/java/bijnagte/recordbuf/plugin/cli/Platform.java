package bijnagte.recordbuf.plugin.cli;

import java.util.Locale;
import java.util.Optional;

/** An operating system and architecture, named the way protoc's Maven classifiers name them. */
record Platform(String os, String arch) {

  /** The platform this JVM runs on, or empty when no protoc binary is built for it. */
  static Optional<Platform> current() {
    return detect(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
  }

  static Optional<Platform> detect(String osName, String osArch) {
    String os = osName.toLowerCase(Locale.ROOT);
    String arch = osArch.toLowerCase(Locale.ROOT);
    String normalizedOs;
    if (os.contains("mac") || os.contains("darwin")) {
      normalizedOs = "osx";
    } else if (os.contains("linux")) {
      normalizedOs = "linux";
    } else if (os.contains("windows")) {
      normalizedOs = "windows";
    } else {
      return Optional.empty();
    }
    String normalizedArch;
    if (arch.equals("amd64") || arch.equals("x86_64")) {
      normalizedArch = "x86_64";
    } else if (arch.equals("aarch64") || arch.equals("arm64")) {
      normalizedArch = "aarch_64";
    } else {
      return Optional.empty();
    }
    // protoc ships no 64-bit ARM Windows or 32-bit builds; the rest of the matrix is the five
    // below.
    Platform p = new Platform(normalizedOs, normalizedArch);
    boolean built =
        switch (p.dir()) {
          case "linux-x86_64", "linux-aarch_64", "osx-x86_64", "osx-aarch_64", "windows-x86_64" ->
              true;
          default -> false;
        };
    return built ? Optional.of(p) : Optional.empty();
  }

  /** The resource directory name, e.g. {@code osx-aarch_64}. */
  String dir() {
    return os + "-" + arch;
  }

  String exeName() {
    return os.equals("windows") ? "protoc.exe" : "protoc";
  }
}
