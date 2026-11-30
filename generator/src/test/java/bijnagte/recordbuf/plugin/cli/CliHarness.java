package bijnagte.recordbuf.plugin.cli;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import picocli.CommandLine;

/** Runs the real command tree in-process against the host protoc, capturing both streams. */
final class CliHarness {
  private CliHarness() {}

  record Result(int exit, String out, String err) {}

  /** Runs with the host protoc appended as {@code --protoc}. */
  static Result run(String... args) {
    List<String> all = new ArrayList<>(List.of(args));
    all.add("--protoc=" + HostProtoc.path());
    return runRaw(all.toArray(String[]::new));
  }

  /** Runs exactly the given arguments. */
  static Result runRaw(String... all) {
    StringWriter out = new StringWriter();
    StringWriter err = new StringWriter();
    CommandLine cmd = RecordbufCommand.commandLine();
    cmd.setOut(new PrintWriter(out, true));
    cmd.setErr(new PrintWriter(err, true));
    int exit = cmd.execute(all);
    return new Result(exit, out.toString(), err.toString());
  }

  static Path write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.writeString(file, text);
  }

  /** A small valid proto directory used by the command tests. */
  static Path orderProtos(Path dir) throws IOException {
    write(
        dir.resolve("acme/order.proto"),
        """
        syntax = "proto3";
        package acme;
        // An order.
        message Order {
          string id = 1;
          int32 quantity = 2;
        }
        """);
    return dir;
  }

  static List<String> relativeFiles(Path root) throws IOException {
    if (!Files.exists(root)) {
      return List.of();
    }
    try (var walk = Files.walk(root)) {
      return walk.filter(Files::isRegularFile)
          .map(p -> root.relativize(p).toString().replace('\\', '/'))
          .sorted()
          .toList();
    }
  }
}
