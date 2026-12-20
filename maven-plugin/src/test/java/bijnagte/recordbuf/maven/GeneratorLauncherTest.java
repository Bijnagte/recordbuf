package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

class GeneratorLauncherTest {

  @Test
  void theCommandLineIsOptionsThenFlagsThenTheSourceDirectoriesAfterTheSeparator() {
    List<String> args =
        GeneratorLauncher.arguments(
            List.of(new File("/p/a"), new File("/p/b")),
            List.of(new File("/i/one")),
            new File("/bin/protoc"),
            new File("/out/java"),
            new File("/out/res"),
            new File("/out/pb"),
            List.of("--avro=true", "--opt", "k=v"));
    assertEquals(
        List.of(
            "generate",
            "-I",
            new File("/i/one").getAbsolutePath(),
            "--protoc",
            new File("/bin/protoc").getAbsolutePath(),
            "--out",
            new File("/out/java").getAbsolutePath(),
            "--resources-out",
            new File("/out/res").getAbsolutePath(),
            "--protobuf-java-out",
            new File("/out/pb").getAbsolutePath(),
            "--avro=true",
            "--opt",
            "k=v",
            "--",
            new File("/p/a").getAbsolutePath(),
            new File("/p/b").getAbsolutePath()),
        args);
  }

  @Test
  void withoutProtobufJavaOrIncludesTheirFlagsAreOmitted() {
    List<String> args =
        GeneratorLauncher.arguments(
            List.of(new File("/p")),
            List.of(),
            new File("/bin/protoc"),
            new File("/out/java"),
            new File("/out/res"),
            null,
            List.of());
    assertEquals(false, args.contains("-I"));
    assertEquals(false, args.contains("--protobuf-java-out"));
    assertEquals("--", args.get(args.size() - 2));
  }

  @Test
  void jvmArgsAreReadFromAJarSkippingBlankLines(@TempDir Path dir) throws IOException {
    Path jar = dir.resolve("generator.jar");
    try (OutputStream out = Files.newOutputStream(jar);
        JarOutputStream jos = new JarOutputStream(out)) {
      jos.putNextEntry(new JarEntry(GeneratorLauncher.JVM_ARGS_RESOURCE));
      jos.write(
          "--add-exports=a/b=ALL-UNNAMED\n\n  --add-opens=c/d=ALL-UNNAMED  \n"
              .getBytes(StandardCharsets.UTF_8));
      jos.closeEntry();
    }
    assertEquals(
        List.of("--add-exports=a/b=ALL-UNNAMED", "--add-opens=c/d=ALL-UNNAMED"),
        GeneratorLauncher.jvmArgs(List.of(jar.toFile())));
  }

  @Test
  void jvmArgsAreReadFromAClassesDirectory(@TempDir Path dir) throws IOException {
    Path resource = dir.resolve(GeneratorLauncher.JVM_ARGS_RESOURCE);
    Files.createDirectories(resource.getParent());
    Files.writeString(resource, "-Dx=y\n");
    assertEquals(List.of("-Dx=y"), GeneratorLauncher.jvmArgs(List.of(dir.toFile())));
  }

  @Test
  void noJvmArgsResourceMeansNoArguments(@TempDir Path dir) throws IOException {
    Path jar = dir.resolve("other.jar");
    try (OutputStream out = Files.newOutputStream(jar);
        JarOutputStream jos = new JarOutputStream(out)) {
      jos.putNextEntry(new JarEntry("x.txt"));
      jos.closeEntry();
    }
    assertEquals(List.of(), GeneratorLauncher.jvmArgs(List.of(jar.toFile())));
  }
}
