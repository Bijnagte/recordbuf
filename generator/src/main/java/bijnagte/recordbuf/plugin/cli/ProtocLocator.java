package bijnagte.recordbuf.plugin.cli;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds a protoc that runs: {@code --protoc}, then the binary bundled in the jar, then {@code
 * protoc} on the {@code PATH}. A candidate counts only if it answers {@code --version}, which also
 * catches an extracted binary on a filesystem mounted no-exec.
 */
final class ProtocLocator {
  private static final Logger LOG = LoggerFactory.getLogger(ProtocLocator.class);

  private final Predicate<Path> runs;
  private final List<Supplier<Optional<Path>>> bundled;
  private final Supplier<Optional<Path>> onPath;

  ProtocLocator(
      Predicate<Path> runs,
      List<Supplier<Optional<Path>>> bundled,
      Supplier<Optional<Path>> onPath) {
    this.runs = runs;
    this.bundled = bundled;
    this.onPath = onPath;
  }

  /** The locator the CLI uses: per-user cache first, then the temp directory, then the PATH. */
  static ProtocLocator standard() {
    return new ProtocLocator(
        ProtocLocator::answersVersion,
        cacheSources().stream()
            .<Supplier<Optional<Path>>>map(cache ->
                () -> {
                  try {
                    return cache.bundledProtoc();
                  } catch (IOException | RuntimeException e) {
                    LOG.debug("cannot extract bundled protoc", e);
                    return Optional.empty();
                  }
                })
            .toList(),
        ProtocLocator::searchPath);
  }

  /** The include directory (well-known types and recordbuf options) from the first usable cache. */
  static Path standardIncludeDir() throws IOException {
    IOException last = null;
    for (ProtocCache cache : cacheSources()) {
      try {
        return cache.includeDir();
      } catch (IOException e) {
        last = e;
      }
    }
    throw last != null ? last : new IOException("no cache directory available");
  }

  private static List<ProtocCache> cacheSources() {
    Platform platform = Platform.current().orElse(new Platform("none", "none"));
    List<ProtocCache> caches = new ArrayList<>();
    // -Drecordbuf.cache.dir pins the cache (the tests use it so they never touch the user's).
    String pinned = System.getProperty("recordbuf.cache.dir");
    if (pinned != null && !pinned.isBlank()) {
      caches.add(new ProtocCache(Path.of(pinned), ProtocCache.classpath(), platform));
      return caches;
    }
    String home = System.getProperty("user.home", ".");
    caches.add(
        new ProtocCache(
            ProtocCache.userCacheRoot(System.getProperty("os.name", ""), System.getenv(), home),
            ProtocCache.classpath(),
            platform));
    String user = System.getProperty("user.name", "user").replaceAll("[^A-Za-z0-9_.-]", "_");
    caches.add(
        new ProtocCache(
            Path.of(System.getProperty("java.io.tmpdir"), "recordbuf-cache-" + user),
            ProtocCache.classpath(),
            platform));
    return caches;
  }

  /**
   * Picks the protoc to run.
   *
   * @param override the {@code --protoc} path; when given it is used or the run fails, never
   *     silently replaced
   */
  Path locate(Optional<Path> override) {
    List<String> tried = new ArrayList<>();
    if (override.isPresent()) {
      Path p = override.get();
      if (runs.test(p)) {
        return p;
      }
      throw new ProtocNotFoundException(
          "--protoc " + p + " does not run (is it protoc, and executable?)");
    }
    for (Supplier<Optional<Path>> source : bundled) {
      Optional<Path> candidate = source.get();
      if (candidate.isPresent()) {
        if (runs.test(candidate.get())) {
          return candidate.get();
        }
        tried.add("bundled protoc at " + candidate.get() + " did not run");
      }
    }
    if (tried.isEmpty()) {
      tried.add("no protoc is bundled in this jar for this platform");
    }
    Optional<Path> path = onPath.get();
    if (path.isPresent()) {
      if (runs.test(path.get())) {
        return path.get();
      }
      tried.add("protoc on PATH at " + path.get() + " did not run");
    } else {
      tried.add("no protoc on PATH");
    }
    throw new ProtocNotFoundException(
        "Could not find a runnable protoc. Tried: "
            + String.join("; ", tried)
            + ". Pass --protoc <path> to use a specific one.");
  }

  private static boolean answersVersion(Path protoc) {
    try {
      Process p =
          new ProcessBuilder(protoc.toString(), "--version")
              .redirectErrorStream(true)
              .redirectOutput(ProcessBuilder.Redirect.DISCARD)
              .start();
      if (!p.waitFor(15, TimeUnit.SECONDS)) {
        p.destroyForcibly();
        return false;
      }
      return p.exitValue() == 0;
    } catch (IOException e) {
      LOG.debug("{} did not start", protoc, e);
      return false;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static Optional<Path> searchPath() {
    Map<String, String> env = System.getenv();
    String path = env.getOrDefault("PATH", "");
    String exe =
        System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")
            ? "protoc.exe"
            : "protoc";
    return Pattern.compile(Pattern.quote(File.pathSeparator))
        .splitAsStream(path)
        .filter(dir -> !dir.isBlank())
        .map(dir -> Path.of(dir, exe))
        .filter(Files::isExecutable)
        .findFirst();
  }
}
