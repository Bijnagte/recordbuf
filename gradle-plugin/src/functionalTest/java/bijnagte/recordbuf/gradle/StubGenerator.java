package bijnagte.recordbuf.gradle;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Builds generator jars for the functional tests: the stub from {@code
 * src/functionalTest/stub-generator}, which has the generator's embedded entry point, and a jar
 * without one.
 */
final class StubGenerator {
  private static final String SOURCE = "bijnagte/recordbuf/plugin/cli/Embedded.java";

  private StubGenerator() {}

  /**
   * Compiles the stub with its {@code VARIANT} constant set and writes it as a jar at {@code jar},
   * replacing a jar already there.
   */
  static Path build(Path jar, String variant) throws IOException {
    Path work = Files.createTempDirectory("stub-generator");
    Path source = work.resolve("src").resolve(SOURCE);
    Files.createDirectories(source.getParent());
    String text =
        Files.readString(
            Path.of(System.getProperty("recordbuf.stubGeneratorSource")).resolve(SOURCE));
    Files.writeString(source, text.replace("@VARIANT@", variant));
    Path classes = work.resolve("classes");
    Files.createDirectories(classes);
    JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
    int exit =
        javac.run(null, null, null, "--release", "17", "-d", classes.toString(), source.toString());
    if (exit != 0) {
      throw new IllegalStateException("the stub generator did not compile");
    }
    Path staging = work.resolve("stub.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(staging));
        Stream<Path> walk = Files.walk(classes)) {
      for (Path file : walk.filter(Files::isRegularFile).sorted().toList()) {
        out.putNextEntry(new JarEntry(classes.relativize(file).toString().replace('\\', '/')));
        out.write(Files.readAllBytes(file));
        out.closeEntry();
      }
    }
    Files.createDirectories(jar.getParent());
    Files.move(staging, jar, StandardCopyOption.REPLACE_EXISTING);
    return jar;
  }

  /** Writes a jar without the generator's embedded entry point. */
  static Path withoutEntryPoint(Path jar) throws IOException {
    return jar(jar, List.of("readme.txt"), "not a generator\n");
  }

  /** Writes a jar holding the given entries, each with the same text. */
  static Path jar(Path jar, List<String> entries, String content) throws IOException {
    Files.createDirectories(jar.getParent());
    try (OutputStream file = Files.newOutputStream(jar);
        JarOutputStream out = new JarOutputStream(file)) {
      for (String entry : entries) {
        out.putNextEntry(new JarEntry(entry));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
      }
    }
    return jar;
  }
}
