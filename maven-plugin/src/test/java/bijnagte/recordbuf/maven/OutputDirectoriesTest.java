package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OutputDirectoriesTest {
  @TempDir Path temp;

  private Path basedir;
  private MavenProject project;

  @BeforeEach
  void aProject() throws IOException {
    basedir = Files.createDirectories(temp.resolve("app"));
    project = new MavenProject();
    project.setFile(basedir.resolve("pom.xml").toFile());
    project.getBuild().setDirectory(path("target"));
    project.getBuild().setSourceDirectory(path("src/main/java"));
    project.getBuild().setTestSourceDirectory(path("src/test/java"));
    Resource resources = new Resource();
    resources.setDirectory(path("src/main/resources"));
    project.addResource(resources);
    Files.createDirectories(basedir.resolve("src/main/java"));
  }

  private String path(String relative) {
    return basedir.resolve(relative).toString();
  }

  private void check(String output) throws IOException, MojoExecutionException {
    OutputDirectories.check(
        List.of(basedir.resolve(output).toFile()),
        project,
        List.of(new File(path("src/main/proto")), new File(path("target/unpacked-protos"))));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "..",
        "src",
        "src/main/java",
        "src/main/java/com/acme",
        "src/test/java",
        "src/main/resources",
        "src/main/proto",
        "target",
        "target/unpacked-protos",
        "target/../src/main/java"
      })
  void anOutputThatHoldsFilesOfTheUserIsRefused(String output) {
    MojoExecutionException e = assertThrows(MojoExecutionException.class, () -> check(output));
    assertTrue(String.valueOf(e.getMessage()).contains("cannot be an output directory"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "target/generated-sources/recordbuf",
        "src/generated/java",
        "src/main/javagen",
        "src/main/resources/schemas",
        "../generated"
      })
  void aDirectoryOfItsOwnPasses(String output) {
    assertDoesNotThrow(() -> check(output));
  }

  @Test
  void aSourceDirectoryInTheBuildDirectoryIsGenerated() {
    project.getBuild().setSourceDirectory(path("target/generated-sources/recordbuf"));
    assertDoesNotThrow(() -> check("target/generated-sources/recordbuf"));
  }

  @Test
  void aLinkToASourceDirectoryIsRefused() throws IOException {
    // Windows makes links only with a privilege.
    assumeFalse(System.getProperty("os.name").startsWith("Windows"));
    Files.createSymbolicLink(basedir.resolve("link"), basedir.resolve("src/main/java"));
    assertThrows(MojoExecutionException.class, () -> check("link"));
  }
}
