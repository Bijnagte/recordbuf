package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProtoRootsTest {
  @TempDir Path dir;

  private File root(String name, String... protos) throws IOException {
    Path root = dir.resolve(name);
    Files.createDirectories(root);
    for (String proto : protos) {
      Path file = root.resolve(proto);
      Files.createDirectories(file.getParent());
      Files.writeString(file, "syntax = \"proto3\";\n");
    }
    return root.toFile();
  }

  @Test
  void disjointRootsWithDistinctProtosPass() throws IOException {
    RecordbufGenerate.checkRoots(
        List.of(root("a", "a/one.proto"), root("b", "b/two.proto")),
        List.of(root("inc", "shared/three.proto")));
  }

  @Test
  void aSourceRootInsideAnIncludeRootFails() throws IOException {
    File include = root("inc", "x/one.proto");
    File source = root("inc/x");
    GradleException e =
        assertThrows(
            GradleException.class,
            () -> RecordbufGenerate.checkRoots(List.of(source), List.of(include)));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("must not overlap"), message);
  }

  @Test
  void theSameRootTwiceFails() throws IOException {
    File source = root("a", "one.proto");
    assertThrows(
        GradleException.class,
        () -> RecordbufGenerate.checkRoots(List.of(source, source), List.of()));
  }

  @Test
  void theSameRelativeProtoUnderTwoRootsFails() throws IOException {
    File first = root("a", "pkg/one.proto");
    File second = root("b", "pkg/one.proto");
    GradleException e =
        assertThrows(
            GradleException.class,
            () -> RecordbufGenerate.checkRoots(List.of(first), List.of(second)));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("pkg/one.proto is in both"), message);
  }
}
