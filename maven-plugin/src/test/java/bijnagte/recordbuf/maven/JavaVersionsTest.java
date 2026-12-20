package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaVersionsTest {
  private static final File JAVA = new File("/jdk/bin/java");

  @Test
  void theFeatureVersionIsReadFromTheSettingsOutput() {
    assertEquals(
        25,
        JavaVersions.parseFeatureVersion(
            "Property settings:\n    java.specification.version = 25\n"));
    assertEquals(
        27,
        JavaVersions.parseFeatureVersion("    java.specification.version = 27\nopenjdk version"));
    assertEquals(8, JavaVersions.parseFeatureVersion("java.specification.version = 1.8"));
  }

  @Test
  void anUnreadableOutputIsNoVersion() {
    assertEquals(-1, JavaVersions.parseFeatureVersion("no such property"));
    assertEquals(-1, JavaVersions.parseFeatureVersion("java.specification.version = x"));
  }

  @Test
  void theMinimumAndEveryNewerJavaPass() {
    assertDoesNotThrow(() -> JavaVersions.require(JavaVersions.MINIMUM, JAVA));
    assertDoesNotThrow(() -> JavaVersions.require(JavaVersions.MINIMUM + 1, JAVA));
    assertDoesNotThrow(() -> JavaVersions.require(40, JAVA));
  }

  @Test
  void anOlderJavaNamesTheMinimumAndTheOverride() {
    MojoExecutionException e =
        assertThrows(MojoExecutionException.class, () -> JavaVersions.require(17, JAVA));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("Java 25 or newer"), message);
    assertTrue(message.contains("is Java 17"), message);
    assertTrue(message.contains("javaExecutable"), message);
  }

  @Test
  void aVersionThatCouldNotBeReadLetsTheRunGoOn() {
    assertDoesNotThrow(() -> JavaVersions.require(-1, JAVA));
  }

  @Test
  void theRunningJavaIsReadByRunningIt(@TempDir Path dir) throws IOException {
    File java = new File(System.getProperty("java.home"), "bin/java");
    assertEquals(Runtime.version().feature(), JavaVersions.featureVersion(java, dir.toFile()));
  }
}
