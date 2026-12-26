package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Generates from {@code .proto} text with the real protoc, for tests of what a schema gives. */
public final class ProtoText {

  private final Path protos;
  private final Path out;

  /** Works in {@code dir}, which must be empty. */
  public ProtoText(Path dir) {
    this.protos = dir.resolve("protos");
    this.out = dir.resolve("out");
  }

  /** Adds a proto3 file with the recordbuf options imported. */
  public ProtoText file(String name, String text) {
    try {
      CliHarness.write(
          protos.resolve(name),
          "syntax = \"proto3\";\nimport \"recordbuf_options.proto\";\n" + text);
      return this;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The content of every generated file by its path, for the given flags of the CLI. */
  public Map<String, String> generate(String... flags) {
    CliHarness.Result r = run(flags);
    assertEquals(0, r.exit(), r.err());
    Map<String, String> files = new TreeMap<>();
    try {
      for (String file : CliHarness.relativeFiles(out)) {
        files.put(file, Files.readString(out.resolve(file)));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return files;
  }

  /** The error that generation fails with. */
  public String error(String... flags) {
    CliHarness.Result r = run(flags);
    assertEquals(1, r.exit(), r.err());
    return r.err();
  }

  private CliHarness.Result run(String... flags) {
    List<String> args =
        new ArrayList<>(List.of("generate", protos.toString(), "--out", out.toString()));
    args.addAll(Arrays.asList(flags));
    return CliHarness.run(args.toArray(String[]::new));
  }
}
