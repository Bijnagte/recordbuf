package bijnagte.recordbuf.plugin.cli;

import java.nio.file.Path;

/** The host platform's protoc, resolved by the build and handed to tests as a system property. */
final class HostProtoc {
  private HostProtoc() {}

  static Path path() {
    String p = System.getProperty("recordbuf.test.protoc");
    if (p == null) {
      throw new IllegalStateException("recordbuf.test.protoc is not set (run through Gradle)");
    }
    return Path.of(p);
  }
}
