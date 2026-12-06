package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The checkstyle {@code IllegalInstantiation} list in {@code config/checkstyle/checkstyle.xml} bans
 * {@code new <node record>(} in generator code, so it must name every public record of the source
 * package, in the qualified form and, for a nested record, in the {@code Outer.Inner} form that
 * source written against an imported outer class uses. The {@link TypeRef} variants are exempt:
 * they are values built through {@code TypeRef} factories that the generator may call directly.
 */
class CheckstyleNodeListTest {

  private static final String PACKAGE = J.class.getPackageName() + ".";

  @Test
  void every_public_record_of_the_source_package_is_banned_in_both_forms() {
    Set<String> listed = listedClasses();
    Set<String> expectedQualified = new TreeSet<>();
    Set<String> missing = new TreeSet<>();
    for (Class<?> type : SourcePackageClasses.all()) {
      if (!type.isRecord() || !Modifier.isPublic(type.getModifiers()) || isTypeRefVariant(type)) {
        continue;
      }
      String qualified = type.getCanonicalName();
      String outerInner = qualified.substring(PACKAGE.length());
      expectedQualified.add(qualified);
      if (!listed.contains(qualified)) {
        missing.add(qualified);
      }
      if (type.isMemberClass() && !listed.contains(outerInner)) {
        missing.add(outerInner);
      }
    }
    assertEquals(Set.of(), missing, "records missing from the IllegalInstantiation list");

    Set<String> listedQualified = new TreeSet<>();
    for (String name : listed) {
      if (name.startsWith(PACKAGE)) {
        listedQualified.add(name);
      }
    }
    assertEquals(expectedQualified, listedQualified, "listed names that are not public records");
  }

  private static boolean isTypeRefVariant(Class<?> type) {
    return TypeRef.class.isAssignableFrom(type);
  }

  private static Set<String> listedClasses() {
    String xml;
    try {
      xml = Files.readString(checkstyleConfig());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Matcher module =
        Pattern.compile(
                "<module name=\"IllegalInstantiation\">.*?name=\"classes\"\\s+value=\"([^\"]*)\"",
                Pattern.DOTALL)
            .matcher(xml);
    assertTrue(module.find(), "no IllegalInstantiation classes property in the checkstyle config");
    Set<String> names = new TreeSet<>();
    Arrays.stream(module.group(1).split(",")).map(String::strip).forEach(names::add);
    return names;
  }

  /** The shared config, found by walking up from the working directory to the repository root. */
  private static Path checkstyleConfig() {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null) {
      Path candidate = dir.resolve("config/checkstyle/checkstyle.xml");
      if (Files.isRegularFile(candidate)) {
        return candidate;
      }
      dir = dir.getParent();
    }
    throw new IllegalStateException("config/checkstyle/checkstyle.xml not found above the cwd");
  }
}
