package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.List;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;

class GenerateActionTest {
  private static final File PROTOC = new File("/t/protoc");
  private static final File JAVA = new File("/t/java");
  private static final File RESOURCES = new File("/t/resources");

  @Test
  void argumentsPutOptionsFirstAndSourceDirectoriesAfterTheSeparator() {
    List<String> args =
        GenerateAction.arguments(
            List.of(new File("/p/a"), new File("/p/b")),
            List.of(new File("/i/x")),
            PROTOC,
            JAVA,
            RESOURCES,
            new File("/t/pj"),
            List.of("--graphql=true", "--opt", "view_suffix=Shape"));

    assertEquals(
        List.of(
            "generate",
            "-I",
            new File("/i/x").getAbsolutePath(),
            "--protoc",
            PROTOC.getAbsolutePath(),
            "--out",
            JAVA.getAbsolutePath(),
            "--resources-out",
            RESOURCES.getAbsolutePath(),
            "--protobuf-java-out",
            new File("/t/pj").getAbsolutePath(),
            "--graphql=true",
            "--opt",
            "view_suffix=Shape",
            "--",
            new File("/p/a").getAbsolutePath(),
            new File("/p/b").getAbsolutePath()),
        args);
  }

  @Test
  void argumentsLeaveOutProtobufJavaAndIncludesWhenThereAreNone() {
    List<String> args =
        GenerateAction.arguments(
            List.of(new File("/p/a")), List.of(), PROTOC, JAVA, RESOURCES, null, List.of());

    assertEquals(
        List.of(
            "generate",
            "--protoc",
            PROTOC.getAbsolutePath(),
            "--out",
            JAVA.getAbsolutePath(),
            "--resources-out",
            RESOURCES.getAbsolutePath(),
            "--",
            new File("/p/a").getAbsolutePath()),
        args);
  }

  @Test
  void aMissingEntryPointNamesTheMinimumGeneratorVersion() {
    GradleException e =
        assertThrows(GradleException.class, () -> GenerateAction.entryPoint("1.2.3"));
    String message = String.valueOf(e.getMessage());

    assertTrue(message.contains("recordbuf-generator 1.2.3 or newer"), message);
    assertTrue(message.contains("recordbufGenerator"), message);
  }
}
