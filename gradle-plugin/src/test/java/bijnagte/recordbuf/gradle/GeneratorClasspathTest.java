package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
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

  @Test
  void aFailedCopyLeavesNoStagingDirectory() throws IOException {
    Path classes = dir.resolve("classes");
    Files.createDirectories(classes);
    Files.writeString(classes.resolve("A.class"), "x");
    try {
      // Hashing skips a dangling link, copying it fails.
      Files.createSymbolicLink(classes.resolve("dangling"), dir.resolve("missing"));
    } catch (UnsupportedOperationException | IOException e) {
      Assumptions.abort("symbolic links are not available: " + e);
    }
    Path cache = dir.resolve("cache");

    assertThrows(
        IOException.class,
        () -> GeneratorClasspath.copyByContentHash(List.of(classes.toFile()), cache));

    try (Stream<Path> left = Files.list(cache)) {
      assertEquals(List.of(), left.toList());
    }
  }

  @Test
  void concurrentCopiesOfTheSameEntryAllSucceedWithOneCopy() throws Exception {
    Path jar = jar("gen.jar", "a.txt", "one");
    Path cache = dir.resolve("cache");
    int threads = 8;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<List<File>>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(
            pool.submit(() -> {
              start.await();
              return GeneratorClasspath.copyByContentHash(List.of(jar.toFile()), cache);
            }));
      }
      start.countDown();
      Set<List<File>> distinct = new HashSet<>();
      for (Future<List<File>> result : results) {
        distinct.add(result.get());
      }
      assertEquals(1, distinct.size());
    } finally {
      pool.shutdownNow();
    }
    try (Stream<Path> entries = Files.list(cache)) {
      assertEquals(1, entries.count(), "no staging directory is left behind");
    }
  }
}
