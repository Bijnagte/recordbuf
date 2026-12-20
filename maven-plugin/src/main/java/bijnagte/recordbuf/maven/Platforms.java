package bijnagte.recordbuf.maven;

import java.util.Locale;
import org.apache.maven.plugin.MojoExecutionException;

/** Names the build machine the way protoc's Maven Central classifiers do. */
final class Platforms {
  private Platforms() {}

  /**
   * The protoc classifier for an operating system and architecture, such as {@code osx-aarch_64}.
   *
   * @param osName the {@code os.name} system property
   * @param osArch the {@code os.arch} system property
   * @throws MojoExecutionException when protoc publishes no binary for the platform
   */
  static String protocClassifier(String osName, String osArch) throws MojoExecutionException {
    String os = osName.toLowerCase(Locale.ROOT);
    String arch = osArch.toLowerCase(Locale.ROOT);
    String normalizedOs = null;
    if (os.contains("mac") || os.contains("darwin")) {
      normalizedOs = "osx";
    } else if (os.contains("linux")) {
      normalizedOs = "linux";
    } else if (os.contains("windows")) {
      normalizedOs = "windows";
    }
    String normalizedArch = null;
    if (arch.equals("amd64") || arch.equals("x86_64")) {
      normalizedArch = "x86_64";
    } else if (arch.equals("aarch64") || arch.equals("arm64")) {
      normalizedArch = "aarch_64";
    }
    String classifier = normalizedOs + "-" + normalizedArch;
    // The five platforms protoc publishes; there is no 64-bit ARM Windows or 32-bit build.
    switch (classifier) {
      case "linux-x86_64", "linux-aarch_64", "osx-x86_64", "osx-aarch_64", "windows-x86_64" -> {
        return classifier;
      }
      default ->
          throw new MojoExecutionException(
              "recordbuf: protoc publishes no binary for this platform (os.name="
                  + osName
                  + ", os.arch="
                  + osArch
                  + "). Set the protoc parameter of the recordbuf plugin to the protoc"
                  + " executable to use, for example <protoc>/path/to/protoc</protoc>.");
    }
  }
}
