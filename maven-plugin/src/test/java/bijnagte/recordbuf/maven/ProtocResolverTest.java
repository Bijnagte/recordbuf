package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.aether.artifact.Artifact;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProtocResolverTest {

  @Test
  void theArtifactIsTheClassifiedExe() {
    Artifact artifact = ProtocResolver.artifact("4.36.2", "osx-aarch_64");
    assertEquals("com.google.protobuf", artifact.getGroupId());
    assertEquals("protoc", artifact.getArtifactId());
    assertEquals("4.36.2", artifact.getVersion());
    assertEquals("osx-aarch_64", artifact.getClassifier());
    assertEquals("exe", artifact.getExtension());
  }

  @Test
  void theCopyIsExecutableAndLeavesTheSourceAlone(@TempDir Path dir) throws IOException {
    Path source = dir.resolve("repo/protoc-4.36.2-linux-x86_64.exe");
    Files.createDirectories(source.getParent());
    Files.writeString(source, "binary");
    source.toFile().setExecutable(false);
    File copy = ProtocResolver.copyExecutable(source.toFile(), dir.resolve("work"));
    assertEquals("binary", Files.readString(copy.toPath()));
    assertTrue(copy.canExecute() || System.getProperty("os.name").startsWith("Windows"));
    assertEquals(dir.resolve("work").toFile(), copy.getParentFile());
  }
}
