package bijnagte.recordbuf.fixture.nativeimage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.apache.avro.specific.SpecificRecordBase;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The native-image metadata the generator writes for the fixtures ({@code native_image=on}) names
 * every generated record and every generated Avro twin, and nothing that does not exist. The
 * fixtures run no native image: this is the structural check that the metadata matches the classes
 * the same run generated.
 */
class NativeImageMetadataTest {

  private static final String METADATA_ROOT = "META-INF/native-image/recordbuf-generated";
  private static final List<Path> GENERATED_ROOTS =
      List.of(
          Path.of("build/generated/sources/recordbuf/main/java"),
          Path.of("build/generated/sources/recordbuf/test/java"));

  /** What the metadata files of the class path register. */
  private record Registered(Set<String> records, Set<String> constructorOnly, Set<String> args) {}

  @Test
  void everyGeneratedRecordIsRegisteredWithAllItsMembers() throws Exception {
    Registered registered = readMetadata();
    Set<String> generated = generatedRecords();

    assertTrue(generated.size() > 100, "records found: " + generated.size());
    Set<String> missing = new TreeSet<>(generated);
    missing.removeAll(registered.records());
    assertEquals(Set.of(), missing, "generated records absent from the metadata");
  }

  @Test
  void everyRegisteredTypeExistsAndHasTheShapeItIsRegisteredFor() throws Exception {
    Registered registered = readMetadata();

    for (String name : registered.records()) {
      Class<?> type = Class.forName(name, false, loader());
      assertTrue(type.isRecord() || type.isSealed(), name + " is not a record or sealed message");
    }
    for (String name : registered.constructorOnly()) {
      assertTrue(
          SpecificRecordBase.class.isAssignableFrom(Class.forName(name, false, loader())),
          name + " is not an Avro record");
    }
  }

  @Test
  void everyGeneratedAvroTwinIsRegisteredAndInitializesAtRunTimeByClassName() throws Exception {
    Registered registered = readMetadata();
    List<Class<?>> twins = new ArrayList<>();
    for (Class<?> type : generatedTopLevelClasses()) {
      if (SpecificRecordBase.class.isAssignableFrom(type)) {
        twins.add(type);
      }
    }

    assertFalse(twins.isEmpty());
    for (Class<?> twin : twins) {
      assertTrue(registered.constructorOnly().contains(twin.getName()), twin.getName());
      assertTrue(
          registered.args().contains(twin.getName()),
          twin.getName() + " is not initialized at run time");
    }
    // Classes, never packages: a package would also initialize its subpackages and every other
    // class in it.
    assertEquals(registered.constructorOnly(), registered.args());
  }

  private static ClassLoader loader() {
    return NativeImageMetadataTest.class.getClassLoader();
  }

  private static Registered readMetadata() throws IOException, URISyntaxException {
    JsonMapper json = new JsonMapper();
    Set<String> records = new TreeSet<>();
    Set<String> constructorOnly = new TreeSet<>();
    Set<String> args = new TreeSet<>();
    Enumeration<URL> roots = loader().getResources(METADATA_ROOT);
    while (roots.hasMoreElements()) {
      try (Stream<Path> files = Files.walk(Path.of(roots.nextElement().toURI()))) {
        for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
          String name = file.getFileName().toString();
          if (name.equals("reachability-metadata.json")) {
            for (JsonNode entry : json.readTree(file.toFile()).get("reflection")) {
              (entry.has("allDeclaredMethods") ? records : constructorOnly)
                  .add(entry.get("type").asString());
            }
          } else if (name.equals("native-image.properties")) {
            String line = Files.readString(file).strip();
            String prefix = "Args = --initialize-at-run-time=";
            assertTrue(line.startsWith(prefix), line);
            args.addAll(List.of(line.substring(prefix.length()).split(",")));
          }
        }
      }
    }
    return new Registered(records, constructorOnly, args);
  }

  /** The top-level classes of every generated Java source of both source sets. */
  private static List<Class<?>> generatedTopLevelClasses() throws Exception {
    List<Class<?>> classes = new ArrayList<>();
    for (Path root : GENERATED_ROOTS) {
      try (Stream<Path> sources = Files.walk(root)) {
        for (Path source : sources.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
          String relative = root.relativize(source).toString();
          String name = relative.substring(0, relative.length() - ".java".length());
          if (!name.endsWith("package-info")) {
            classes.add(Class.forName(name.replace('/', '.'), false, loader()));
          }
        }
      }
    }
    return classes;
  }

  /** The binary names of every record declared in a generated source, nested ones included. */
  private static Set<String> generatedRecords() throws Exception {
    Set<String> records = new TreeSet<>();
    for (Class<?> top : generatedTopLevelClasses()) {
      collectRecords(top, records);
    }
    return records;
  }

  private static void collectRecords(Class<?> type, Set<String> out) {
    if (type.isRecord()) {
      out.add(type.getName());
    }
    for (Class<?> nested : type.getDeclaredClasses()) {
      collectRecords(nested, out);
    }
  }
}
