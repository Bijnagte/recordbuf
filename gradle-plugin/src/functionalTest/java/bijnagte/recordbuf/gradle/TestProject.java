package bijnagte.recordbuf.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;

/** A Gradle project in a temporary directory, built through TestKit with the plugin under test. */
final class TestProject {
  final Path dir;

  /** The project in {@code dir}; its real path, since Gradle canonicalizes the project dir. */
  TestProject(Path dir) {
    try {
      this.dir = dir.toRealPath();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Writes a file relative to the project directory, creating its parents. */
  TestProject file(String path, String content) throws IOException {
    Path file = dir.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    return this;
  }

  /**
   * Writes {@code settings.gradle.kts} and a Kotlin {@code build.gradle.kts} that applies {@code
   * java} and the plugin, uses Maven Central, and takes the generator from {@code generatorJar},
   * followed by {@code rest}.
   */
  TestProject kotlinBuild(Path generatorJar, String rest) throws IOException {
    file("settings.gradle.kts", "rootProject.name = \"demo\"\n");
    return file(
        "build.gradle.kts",
        """
        plugins {
            java
            id("io.github.bijnagte.recordbuf")
        }
        repositories { mavenCentral() }
        dependencies { recordbufGenerator(files("%s")) }
        """
                .formatted(slashes(generatorJar))
            + rest);
  }

  /**
   * Copies this project, without its {@code build} and {@code .gradle} directories, to {@code
   * target}.
   */
  TestProject copyTo(Path target) throws IOException {
    try (Stream<Path> walk = Files.walk(dir)) {
      for (Path from : (Iterable<Path>) walk::iterator) {
        Path relative = dir.relativize(from);
        if (relative.startsWith("build") || relative.startsWith(".gradle")) {
          continue;
        }
        Path to = target.resolve(relative.toString());
        if (Files.isDirectory(from)) {
          Files.createDirectories(to);
        } else {
          Files.copy(from, to);
        }
      }
    }
    return new TestProject(target);
  }

  /** The path with forward slashes, for a build script string on any OS. */
  static String slashes(Path path) {
    return path.toAbsolutePath().toString().replace('\\', '/');
  }

  BuildResult build(String... args) {
    return runner(args).build();
  }

  BuildResult buildAndFail(String... args) {
    return runner(args).buildAndFail();
  }

  private GradleRunner runner(String... args) {
    List<String> all = new ArrayList<>(Arrays.asList(args));
    all.add("--stacktrace");
    all.add("--warning-mode=fail");
    return GradleRunner.create()
        .withProjectDir(dir.toFile())
        .withPluginClasspath()
        .withArguments(all);
  }

  Path path(String relative) {
    return dir.resolve(relative);
  }

  String read(String relative) throws IOException {
    return Files.readString(dir.resolve(relative));
  }

  boolean exists(String relative) {
    return Files.exists(dir.resolve(relative));
  }

  /** The arguments the stub generator received for a source set's task, one per element. */
  List<String> stubArgs(String sourceSet) throws IOException {
    return read("build/generated/resources/recordbuf/" + sourceSet + "/stub/args.txt")
        .lines()
        .toList();
  }

  /** The proto source directories the stub received: the arguments after {@code --}. */
  List<String> stubInputs(String sourceSet) throws IOException {
    List<String> args = stubArgs(sourceSet);
    return args.subList(args.indexOf("--") + 1, args.size());
  }
}
