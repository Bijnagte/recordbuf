package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProtoInputsTest {

  private static Path touch(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.writeString(file, "syntax = \"proto3\";\n");
  }

  @Test
  void aDirectoryIsScannedRecursivelyAndIsItsOwnRoot(@TempDir Path tmp) throws IOException {
    touch(tmp.resolve("a.proto"));
    touch(tmp.resolve("sub/b.proto"));
    touch(tmp.resolve("sub/readme.txt"));
    ProtoInputs in = ProtoInputs.discover(List.of(tmp), List.of());
    assertEquals(List.of("a.proto", "sub/b.proto"), in.files());
    assertEquals(List.of(tmp.toAbsolutePath().normalize()), in.roots());
  }

  @Test
  void aFileUnderAnIncludeRootIsNamedRelativeToIt(@TempDir Path tmp) throws IOException {
    Path f = touch(tmp.resolve("proto/acme/v1/x.proto"));
    ProtoInputs in = ProtoInputs.discover(List.of(f), List.of(tmp.resolve("proto")));
    assertEquals(List.of("acme/v1/x.proto"), in.files());
    assertEquals(List.of(tmp.resolve("proto").toAbsolutePath().normalize()), in.roots());
  }

  @Test
  void aLooseFileMakesItsParentTheRoot(@TempDir Path tmp) throws IOException {
    Path f = touch(tmp.resolve("loose/x.proto"));
    ProtoInputs in = ProtoInputs.discover(List.of(f), List.of());
    assertEquals(List.of("x.proto"), in.files());
    assertEquals(List.of(f.getParent().toAbsolutePath().normalize()), in.roots());
  }

  @Test
  void nestedRootsCollapseIntoTheOuterOne(@TempDir Path tmp) throws IOException {
    touch(tmp.resolve("sub/b.proto"));
    ProtoInputs in = ProtoInputs.discover(List.of(tmp, tmp.resolve("sub")), List.of(tmp));
    assertEquals(List.of(tmp.toAbsolutePath().normalize()), in.roots());
    assertEquals(List.of("sub/b.proto"), in.files(), "the same file is listed once");
  }

  @Test
  void anEmptyDirectoryIsAnErrorNamingThePath(@TempDir Path tmp) {
    var e =
        assertThrows(
            IllegalArgumentException.class, () -> ProtoInputs.discover(List.of(tmp), List.of()));
    assertTrue(e.getMessage().contains(tmp.toString()), e.getMessage());
    assertTrue(e.getMessage().contains(".proto"), e.getMessage());
  }

  @Test
  void aMissingPathIsAnError(@TempDir Path tmp) {
    var e =
        assertThrows(
            IllegalArgumentException.class,
            () -> ProtoInputs.discover(List.of(tmp.resolve("nope.proto")), List.of()));
    assertTrue(e.getMessage().contains("nope.proto"), e.getMessage());
  }

  @Test
  void aNonProtoFileIsAnError(@TempDir Path tmp) throws IOException {
    Path f = Files.writeString(tmp.resolve("x.txt"), "hi");
    var e =
        assertThrows(
            IllegalArgumentException.class, () -> ProtoInputs.discover(List.of(f), List.of()));
    assertTrue(e.getMessage().contains("x.txt"), e.getMessage());
  }

  @Test
  void noInputsIsAnError() {
    assertThrows(IllegalArgumentException.class, () -> ProtoInputs.discover(List.of(), List.of()));
  }
}
