package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForkMainTest {

  @Test
  void runDelegatesToTheGeneratorsEntryPointAndReturnsItsExitCode() {
    StringWriter err = new StringWriter();
    StringWriter out = new StringWriter();
    // The generator is on the test classpath; an unknown command is a usage error (exit 2).
    int exit =
        ForkMain.run(
            new String[] {"no-such-command"}, new PrintWriter(out), new PrintWriter(err));
    assertEquals(2, exit);
    assertTrue(err.toString().contains("no-such-command"), err.toString());
  }

  @Test
  void commandPutsJvmArgsCacheDirClasspathAndMainBeforeTheGenerateArguments() {
    List<String> command =
        GeneratorLauncher.command(
            new File("/jdk/bin/java"),
            List.of("--add-exports=a/b=ALL-UNNAMED"),
            List.of(new File("/p.jar"), new File("/g.jar")),
            new File("/cache"),
            List.of("generate", "--", "/protos"));
    assertEquals(
        List.of(
            new File("/jdk/bin/java").getAbsolutePath(),
            "--add-exports=a/b=ALL-UNNAMED",
            "-Drecordbuf.cache.dir=" + new File("/cache").getAbsolutePath(),
            "-cp",
            new File("/p.jar").getAbsolutePath()
                + File.pathSeparator
                + new File("/g.jar").getAbsolutePath(),
            ForkMain.class.getName(),
            "generate",
            "--",
            "/protos"),
        command);
  }

  @Test
  void commandOmitsTheCacheDirWhenUnset() {
    List<String> command =
        GeneratorLauncher.command(
            new File("/j"), List.of(), List.of(new File("/p.jar")), null, List.of("generate"));
    assertEquals(false, command.stream().anyMatch(a -> a.startsWith("-Drecordbuf.cache.dir")));
  }

  @Test
  void aRealForkWithoutAGeneratorExitsWithTheEntryPointCodeAndItsMessage(@TempDir Path dir)
      throws IOException, URISyntaxException {
    File self = new File(ForkMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    File java = new File(System.getProperty("java.home"), "bin/java");
    GeneratorLauncher.Result result =
        GeneratorLauncher.execute(
            GeneratorLauncher.command(java, List.of(), List.of(self), null, List.of("generate")),
            dir.toFile());
    assertEquals(ForkMain.NO_ENTRY_POINT, result.exitCode());
    assertTrue(result.output().contains("no embedded entry point"), result.output());
  }
}
