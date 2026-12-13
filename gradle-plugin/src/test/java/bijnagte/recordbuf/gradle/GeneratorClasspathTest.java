package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeneratorClasspathTest {
  @TempDir Path dir;

  private Path jar(String name, String entry, String content) throws IOException {
    Path jar = dir.resolve("in").resolve(name);
    Files.createDirectories(jar.getParent());
    try (OutputStream file = Files.newOutputStream(jar);
        JarOutputStream out = new JarOutputStream(file)) {
      out.putNextEntry(new JarEntry(entry));
      out.write(content.getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
    return jar;
  }

  @Test
  void aJarRebuiltAtTheSamePathIsCopiedToANewPath() throws IOException {
    Path cache = dir.resolve("cache");
    Path jar = jar("gen.jar", "a.txt", "one");
    List<File> first = GeneratorClasspath.copyByContentHash(List.of(jar.toFile()), cache);
    List<File> again = GeneratorClasspath.copyByContentHash(List.of(jar.toFile()), cache);

    jar("gen.jar", "a.txt", "two");
    List<File> rebuilt = GeneratorClasspath.copyByContentHash(List.of(jar.toFile()), cache);

    assertEquals(first, again);
    assertNotEquals(first, rebuilt);
    assertEquals("gen.jar", rebuilt.get(0).getName());
    assertEquals(Files.size(jar), Files.size(rebuilt.get(0).toPath()));
  }

  @Test
  void aDirectoryEntryIsCopiedWithItsContents() throws IOException {
    Path classes = dir.resolve("classes");
    Files.createDirectories(classes.resolve("p"));
    Files.writeString(classes.resolve("p/A.class"), "x");

    List<File> copies =
        GeneratorClasspath.copyByContentHash(List.of(classes.toFile()), dir.resolve("cache"));

    assertEquals("x", Files.readString(copies.get(0).toPath().resolve("p/A.class")));
  }

  @Test
  void jvmArgsComeFromTheGeneratorResource() throws IOException {
    Path other = jar("other.jar", "x.txt", "x");
    Path generator =
        jar(
            "generator.jar",
            GeneratorClasspath.JVM_ARGS_RESOURCE,
            "--add-exports=a/b=ALL-UNNAMED\n\n--add-exports=c/d=ALL-UNNAMED\n");

    assertEquals(
        List.of("--add-exports=a/b=ALL-UNNAMED", "--add-exports=c/d=ALL-UNNAMED"),
        GeneratorClasspath.jvmArgs(List.of(other.toFile(), generator.toFile())));
    assertEquals(List.of(), GeneratorClasspath.jvmArgs(List.of(other.toFile())));
  }
}
