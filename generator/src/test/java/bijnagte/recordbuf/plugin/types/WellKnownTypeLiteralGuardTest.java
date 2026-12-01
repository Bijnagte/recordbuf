package bijnagte.recordbuf.plugin.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Keeps well-known-type decisions on {@link WellKnownType}: no generator source outside this
 * package spells a registry member's FQN as a string literal. A writer that needs the name reads
 * {@code wkt.fqn()}, and a writer that needs the decision switches over the constant.
 */
class WellKnownTypeLiteralGuardTest {

  /** The plugin's own sources, relative to the generator module (the Gradle test working dir). */
  private static final Path PLUGIN_SOURCES =
      Path.of("src", "main", "java", "bijnagte", "recordbuf", "plugin");

  /** The FQNs a writer must not spell, with and without the leading slash a type URL may carry. */
  private static final Set<String> FORBIDDEN_LITERALS =
      Arrays.stream(WellKnownType.values())
          .flatMap(wkt -> Stream.of(wkt.fqn(), "/" + wkt.fqn()))
          .collect(Collectors.toUnmodifiableSet());

  private static final String FAILURE_PREFIX =
      "WKT FQN string literal outside plugin/types (use wkt.fqn() or switch over WellKnownType): ";

  /** One string literal of a Java source: its 1-based line and its raw content. */
  private record Literal(int line, String value) {}

  @Test
  void noRegistryFqnIsAStringLiteralOutsideTheRegistry() throws IOException {
    List<Path> files = javaSourcesOutsideTheRegistry();
    assertFalse(files.isEmpty(), "no generator sources under " + PLUGIN_SOURCES);

    List<String> hits = new ArrayList<>();
    for (Path file : files) {
      for (Literal literal : stringLiterals(Files.readString(file))) {
        if (FORBIDDEN_LITERALS.contains(literal.value())) {
          hits.add(file + ":" + literal.line() + " \"" + literal.value() + "\"");
        }
      }
    }
    assertTrue(hits.isEmpty(), () -> FAILURE_PREFIX + String.join("; ", hits));
  }

  @Test
  void commentsAndCharacterLiteralsAreNotStringLiterals() {
    String source =
        """
        // "google.protobuf.Timestamp"
        /* "google.protobuf.Duration" */
        char quote = '"';
        String empty = "google.protobuf.Empty";
        """;

    assertEquals(List.of(new Literal(4, "google.protobuf.Empty")), stringLiterals(source));
  }

  private static List<Path> javaSourcesOutsideTheRegistry() throws IOException {
    try (Stream<Path> walk = Files.walk(PLUGIN_SOURCES)) {
      return walk.filter(p -> p.toString().endsWith(".java"))
          .filter(p -> !PLUGIN_SOURCES.relativize(p).startsWith("types"))
          // TODO(U3 merge): remove this exclusion. The Avro package is converted in another
          // worktree; the supervisor removes this line when the Avro change is merged.
          .filter(p -> !PLUGIN_SOURCES.relativize(p).startsWith("avro"))
          .sorted()
          .toList();
    }
  }

  /**
   * The string literals of a Java source, with comments and character literals skipped. A scanner,
   * not a parser: it knows the lexical forms the generator sources use (line and block comments,
   * character literals, string literals and text blocks).
   */
  private static List<Literal> stringLiterals(String source) {
    List<Literal> out = new ArrayList<>();
    int n = source.length();
    int line = 1;
    int i = 0;
    while (i < n) {
      char c = source.charAt(i);
      if (c == '\n') {
        line++;
        i++;
      } else if (source.startsWith("//", i)) {
        int end = source.indexOf('\n', i);
        i = end < 0 ? n : end;
      } else if (source.startsWith("/*", i)) {
        int end = source.indexOf("*/", i + 2);
        int stop = end < 0 ? n : end + 2;
        line += newlines(source, i, stop);
        i = stop;
      } else if (source.startsWith("\"\"\"", i)) {
        int end = source.indexOf("\"\"\"", i + 3);
        int stop = end < 0 ? n : end + 3;
        line += newlines(source, i, stop);
        i = stop;
      } else if (c == '"') {
        int start = i + 1;
        int j = start;
        while (j < n && source.charAt(j) != '"' && source.charAt(j) != '\n') {
          j += source.charAt(j) == '\\' ? 2 : 1;
        }
        int stop = Math.min(j, n);
        out.add(new Literal(line, source.substring(start, stop)));
        i = stop + 1;
      } else if (c == '\'') {
        int j = i + 1;
        while (j < n && source.charAt(j) != '\'' && source.charAt(j) != '\n') {
          j += source.charAt(j) == '\\' ? 2 : 1;
        }
        i = Math.min(j, n) + 1;
      } else {
        i++;
      }
    }
    return out;
  }

  private static int newlines(String source, int from, int to) {
    int count = 0;
    for (int k = from; k < to; k++) {
      if (source.charAt(k) == '\n') count++;
    }
    return count;
  }
}
