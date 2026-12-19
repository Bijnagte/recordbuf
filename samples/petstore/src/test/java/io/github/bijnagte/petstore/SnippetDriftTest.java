package io.github.bijnagte.petstore;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies that the committed docs snippets match the sample's generated output.
 *
 * <p>Each snippet under {@code site/docs/snippets} is a copy of a generated file with
 * mkdocs-material annotation markers ({@code (1)}, {@code (2)}, …) added by hand. This test strips
 * those markers and compares the result against the generated file, so a generator change that
 * should be mirrored in the docs — or an annotation form the stripper misses — fails the build with
 * the diff instead of shipping a stale snippet.
 */
class SnippetDriftTest {

  @Test
  void snippetsMatchGeneratedSources() throws IOException {
    Path repoRoot = findRepoRoot();
    Path snippetsDir = repoRoot.resolve("site/docs/snippets");
    Path sampleRoot = Paths.get("").toAbsolutePath();

    Map<String, String> inventory = readInventory(snippetsDir.resolve("inventory.json"));

    List<String> problems = new ArrayList<>();

    // Every snippet file on disk must be inventoried, and vice versa.
    try (Stream<Path> walk = Files.walk(snippetsDir)) {
      List<String> onDisk =
          walk.filter(Files::isRegularFile)
              .map(p -> snippetsDir.relativize(p).toString().replace('\\', '/'))
              .filter(p -> !p.equals("inventory.json"))
              .sorted()
              .toList();
      for (String file : onDisk) {
        if (!inventory.containsKey(file)) {
          problems.add("snippet file not in inventory.json: " + file);
        }
      }
    }
    for (String file : inventory.keySet()) {
      if (!Files.exists(snippetsDir.resolve(file))) {
        problems.add("inventory.json lists a snippet that does not exist: " + file);
      }
    }

    for (Map.Entry<String, String> entry : inventory.entrySet()) {
      Path snippet = snippetsDir.resolve(entry.getKey());
      Path source = sampleRoot.resolve(entry.getValue());
      if (!Files.exists(snippet) || !Files.exists(source)) {
        continue; // reported by the checks above
      }
      List<String> snippetLines = stripMarkers(snippet, Files.readAllLines(snippet));
      List<String> sourceLines = stripMarkers(source, Files.readAllLines(source));
      if (!snippetLines.equals(sourceLines)) {
        problems.add(
            entry.getKey()
                + " does not match the generated source"
                + "\n  snippet:  "
                + repoRoot.relativize(snippet)
                + "\n  generated: "
                + repoRoot.relativize(source)
                + "\n"
                + diff("snippet", "generated", snippetLines, sourceLines));
      }
    }

    assertTrue(
        problems.isEmpty(),
        "docs snippets are out of sync with the generated sources of the petstore sample:"
            + "\n\n"
            + String.join("\n\n", problems));
  }

  /**
   * Strips the mkdocs-material annotation markers from a snippet's lines.
   *
   * <p>Which comment syntax carries the markers depends on the file type: {@code (1)} and friends
   * live in {@code //} comments in Java and proto files, and in {@code #} comments in GraphQL
   * schema files. A file type with no comments, such as an Avro {@code .avsc} schema (JSON),
   * carries no annotation markers; its snippet copy may still hold {@code // --8<-- [start:NAME]}
   * range lines, which are dropped here and by the Snippets extension when it embeds the range.
   */
  private static List<String> stripMarkers(Path file, List<String> lines) {
    String name = file.getFileName().toString();
    String commentToken;
    if (name.endsWith(".java") || name.endsWith(".proto")) {
      commentToken = "//";
    } else if (name.endsWith(".graphql") || name.endsWith(".graphqls")) {
      commentToken = "#";
    } else {
      Pattern section = Pattern.compile("^\\s*//\\s*--8<--\\s*\\[(start|end):.*\\]\\s*$");
      return lines.stream().filter(line -> !section.matcher(line).matches()).toList();
    }
    String quoted = Pattern.quote(commentToken);

    // Two targeted passes rather than one catch-all: a marker either sits alone on its
    // line or trails the code it annotates.
    Pattern standalone = Pattern.compile("^\\s*" + quoted + "\\s*\\(\\d+\\)\\s*$");
    Pattern trailing = Pattern.compile("\\s*" + quoted + "\\s*\\(\\d+\\)\\s*$");
    Pattern middle = Pattern.compile("^(.*" + quoted + ".*)(\\s*\\(\\d+\\)!)(.*)$");
    Pattern snippet = Pattern.compile("^\\s*" + quoted + "\\s*--8<--\\s*\\[(start|end):.*\\]\\s*$");

    List<String> stripped = new ArrayList<>(lines.size());
    for (String line : lines) {
      var middleMatcher = middle.matcher(line);
      if (middleMatcher.matches()) {
        // remove the capture group
        stripped.add(middleMatcher.group(1) + middleMatcher.group(3));

      } else if (standalone.matcher(line).matches() || snippet.matcher(line).matches()) {
        continue;
      } else {
        stripped.add(trailing.matcher(line).replaceFirst(""));
      }
    }
    return stripped;
  }

  private static Map<String, String> readInventory(Path inventoryFile) throws IOException {
    ObjectMapper mapper = new ObjectMapper();
    JsonNode tree = mapper.readTree(inventoryFile.toFile());
    Map<String, String> inventory = new LinkedHashMap<>();
    for (Map.Entry<String, JsonNode> entry : tree.properties()) {
      inventory.put(entry.getKey(), entry.getValue().asText());
    }
    return inventory;
  }

  private static Path findRepoRoot() {
    Path dir = Paths.get("").toAbsolutePath();
    while (dir != null && !Files.exists(dir.resolve("site/docs/snippets/inventory.json"))) {
      dir = dir.getParent();
    }
    if (dir == null) {
      throw new IllegalStateException("could not find the repo root (no site/docs/snippets)");
    }
    return dir;
  }

  /** Returns a unified-ish diff of two line lists: {@code -} lines only in {@code a}. */
  private static String diff(String aLabel, String bLabel, List<String> a, List<String> b) {
    int[][] dp = new int[a.size() + 1][b.size() + 1];
    for (int i = a.size() - 1; i >= 0; i--) {
      for (int j = b.size() - 1; j >= 0; j--) {
        dp[i][j] =
            a.get(i).equals(b.get(j)) ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
      }
    }

    List<String> ops = new ArrayList<>();
    int i = 0;
    int j = 0;
    while (i < a.size() && j < b.size()) {
      if (a.get(i).equals(b.get(j))) {
        ops.add("  " + a.get(i));
        i++;
        j++;
      } else if (dp[i + 1][j] >= dp[i][j + 1]) {
        ops.add("- " + a.get(i));
        i++;
      } else {
        ops.add("+ " + b.get(j));
        j++;
      }
    }
    while (i < a.size()) {
      ops.add("- " + a.get(i));
      i++;
    }
    while (j < b.size()) {
      ops.add("+ " + b.get(j));
      j++;
    }

    // Keep the changes and three lines of context around them.
    boolean[] keep = new boolean[ops.size()];
    for (int k = 0; k < ops.size(); k++) {
      if (!ops.get(k).startsWith("  ")) {
        for (int m = Math.max(0, k - 3); m <= Math.min(ops.size() - 1, k + 3); m++) {
          keep[m] = true;
        }
      }
    }

    StringBuilder out = new StringBuilder();
    out.append("--- ").append(aLabel).append("\n");
    out.append("+++ ").append(bLabel).append("\n");
    int runStart = -1;
    for (int k = 0; k <= ops.size(); k++) {
      boolean keepOp = k < ops.size() && keep[k];
      if (keepOp && runStart < 0) {
        runStart = k;
      } else if (!keepOp && runStart >= 0) {
        out.append("@@\n");
        for (int m = runStart; m < k; m++) {
          out.append(ops.get(m)).append("\n");
        }
        runStart = -1;
      }
    }
    return out.toString();
  }
}
