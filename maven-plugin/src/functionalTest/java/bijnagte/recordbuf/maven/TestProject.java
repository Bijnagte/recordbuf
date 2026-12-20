package bijnagte.recordbuf.maven;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * A scratch Maven project and a scratch local repository for the functional tests.
 *
 * <p>The repository holds the plugin under test and a generator at the plugin's own version, which
 * is the stub: the real generator is never needed. Builds run through the module's own Maven
 * Wrapper, against that repository.
 */
final class TestProject {
  static final String GROUP = "io.github.bijnagte.recordbuf";

  /** The outcome of a Maven run. */
  record Result(int exitCode, String output) {
    boolean succeeded() {
      return exitCode == 0;
    }
  }

  private final Path root;
  private final Path repository;
  private final String pluginVersion = System.getProperty("recordbuf.pluginVersion");

  TestProject(Path root, Path repository) {
    this.root = root;
    this.repository = repository;
  }

  Path root() {
    return root;
  }

  /**
   * Installs the plugin under test, and the stub generator at the plugin's version, into the
   * repository.
   */
  static void installPlugin(Path repository) throws IOException {
    String version = System.getProperty("recordbuf.pluginVersion");
    Path pluginDir =
        repository.resolve(GROUP.replace('.', '/') + "/recordbuf-maven-plugin/" + version);
    Files.createDirectories(pluginDir);
    Files.copy(
        Path.of(System.getProperty("recordbuf.pluginJar")),
        pluginDir.resolve("recordbuf-maven-plugin-" + version + ".jar"),
        StandardCopyOption.REPLACE_EXISTING);
    Files.copy(
        Path.of(System.getProperty("recordbuf.pluginPom")),
        pluginDir.resolve("recordbuf-maven-plugin-" + version + ".pom"),
        StandardCopyOption.REPLACE_EXISTING);
    installGenerator(
        repository,
        version,
        StubGenerator.build(
            repository.resolveSibling("stub-" + version + ".jar"), "stub-" + version));
  }

  /** Installs a jar as {@code recordbuf-generator} at a version, with a dependency-free POM. */
  static void installGenerator(Path repository, String version, Path jar) throws IOException {
    Path dir = repository.resolve(GROUP.replace('.', '/') + "/recordbuf-generator/" + version);
    Files.createDirectories(dir);
    Files.copy(
        jar,
        dir.resolve("recordbuf-generator-" + version + ".jar"),
        StandardCopyOption.REPLACE_EXISTING);
    Files.writeString(
        dir.resolve("recordbuf-generator-" + version + ".pom"),
        "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
            + "  <modelVersion>4.0.0</modelVersion>\n"
            + "  <groupId>"
            + GROUP
            + "</groupId>\n"
            + "  <artifactId>recordbuf-generator</artifactId>\n"
            + "  <version>"
            + version
            + "</version>\n"
            + "</project>\n");
  }

  /** A plugin dependency that replaces the generator with another version. */
  static String generatorDependency(String version) {
    return """
          <dependency>
            <groupId>%s</groupId>
            <artifactId>recordbuf-generator</artifactId>
            <version>%s</version>
          </dependency>
    """
        .formatted(GROUP, version);
  }

  /** Writes a file under the project. */
  TestProject file(String relative, String content) throws IOException {
    Path file = root.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    return this;
  }

  /**
   * Writes the project's POM: the plugin with the given goals and configuration and, when not
   * empty, plugin dependencies that override the generator.
   */
  TestProject pom(String goals, String configuration, String pluginDependencies)
      throws IOException {
    return file(
        "pom.xml",
        "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
            + "  <modelVersion>4.0.0</modelVersion>\n"
            + "  <groupId>t</groupId>\n"
            + "  <artifactId>app</artifactId>\n"
            + "  <version>1</version>\n"
            + "  <properties>\n"
            + "    <maven.compiler.release>17</maven.compiler.release>\n"
            + "    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>\n"
            + "  </properties>\n"
            + "  <build>\n"
            + "    <plugins>\n"
            + "      <plugin>\n"
            + "        <groupId>"
            + GROUP
            + "</groupId>\n"
            + "        <artifactId>recordbuf-maven-plugin</artifactId>\n"
            + "        <version>"
            + pluginVersion
            + "</version>\n"
            + (pluginDependencies.isEmpty()
                ? ""
                : "        <dependencies>\n" + pluginDependencies + "        </dependencies>\n")
            + "        <executions>\n"
            + "          <execution>\n"
            + "            <goals>\n"
            + goals
            + "            </goals>\n"
            + "          </execution>\n"
            + "        </executions>\n"
            + "        <configuration>\n"
            + configuration
            + "        </configuration>\n"
            + "      </plugin>\n"
            + "    </plugins>\n"
            + "  </build>\n"
            + "</project>\n");
  }

  /** The usual POM: both goals and no extra configuration. */
  TestProject defaultPom() throws IOException {
    return pom(
        "              <goal>generate</goal>\n              <goal>generate-test</goal>\n", "", "");
  }

  /** Runs Maven with the goals or phases, with extra environment variables. */
  Result run(Map<String, String> environment, String... goals)
      throws IOException, InterruptedException {
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    String wrapper = System.getProperty("recordbuf.mvnw");
    List<String> command = new ArrayList<>();
    command.add(windows ? wrapper + ".cmd" : wrapper);
    command.add("--batch-mode");
    command.add("--no-transfer-progress");
    command.add("-Dmaven.repo.local=" + repository);
    command.add("-Drecordbuf.cache.dir=" + root.resolve("recordbuf-cache"));
    command.addAll(List.of(goals));
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.directory(root.toFile());
    builder.redirectErrorStream(true);
    builder.environment().putAll(environment);
    Process process = builder.start();
    process.getOutputStream().close();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (!process.waitFor(10, TimeUnit.MINUTES)) {
      process.destroyForcibly();
      throw new IllegalStateException("maven did not finish:\n" + output);
    }
    return new Result(process.exitValue(), output);
  }

  /** Runs Maven with the goals or phases. */
  Result run(String... goals) throws IOException, InterruptedException {
    return run(Map.of(), goals);
  }
}
