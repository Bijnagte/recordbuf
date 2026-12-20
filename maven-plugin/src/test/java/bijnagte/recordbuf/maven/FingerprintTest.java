package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FingerprintTest {
  @TempDir Path dir;

  private File proto(String name, String content) throws IOException {
    Path file = dir.resolve("protos").resolve(name);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    return dir.resolve("protos").toFile();
  }

  private static String hash(List<String> command, File root) throws IOException {
    return new Fingerprint().strings(command).protos(List.of(root)).hash();
  }

  @Test
  void sameInputsSameHash() throws IOException {
    File root = proto("a.proto", "message A {}");
    assertEquals(hash(List.of("generate"), root), hash(List.of("generate"), root));
  }

  @Test
  void aChangedCommandChangesTheHash() throws IOException {
    File root = proto("a.proto", "message A {}");
    assertNotEquals(
        hash(List.of("generate"), root), hash(List.of("generate", "--avro=true"), root));
  }

  @Test
  void aChangedProtoAnAddedProtoAndARenamedProtoChangeTheHash() throws IOException {
    File root = proto("a.proto", "message A {}");
    String before = hash(List.of("g"), root);
    proto("a.proto", "message A { int32 x = 1; }");
    String edited = hash(List.of("g"), root);
    assertNotEquals(before, edited);
    proto("b.proto", "message B {}");
    String added = hash(List.of("g"), root);
    assertNotEquals(edited, added);
    Files.move(dir.resolve("protos/b.proto"), dir.resolve("protos/c.proto"));
    assertNotEquals(added, hash(List.of("g"), root));
  }

  @Test
  void aNonProtoFileDoesNotChangeTheHash() throws IOException {
    File root = proto("a.proto", "message A {}");
    String before = hash(List.of("g"), root);
    Files.writeString(dir.resolve("protos/notes.txt"), "x");
    assertEquals(before, hash(List.of("g"), root));
  }

  @Test
  void aRebuiltToolChangesTheHash() throws IOException {
    Path jar = dir.resolve("generator.jar");
    Files.writeString(jar, "one");
    String before = new Fingerprint().tools(List.of(jar.toFile())).hash();
    Files.writeString(jar, "longer content");
    assertNotEquals(before, new Fingerprint().tools(List.of(jar.toFile())).hash());
  }
}
