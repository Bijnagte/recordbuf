package bijnagte.recordbuf.codegen.source;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Lists the compiled classes of the source package, for the reflection tests over the DSL. */
final class SourcePackageClasses {

  private SourcePackageClasses() {}

  /** Every class of the package, top-level and nested, except {@code package-info}. */
  static List<Class<?>> all() {
    String pkg = J.class.getPackageName();
    Path dir;
    try {
      Path root = Path.of(J.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      dir = root.resolve(pkg.replace('.', '/'));
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
    List<String> names;
    try (Stream<Path> files = Files.list(dir)) {
      names =
          files
              .map(p -> p.getFileName().toString())
              .filter(n -> n.endsWith(".class") && !n.equals("package-info.class"))
              .map(n -> n.substring(0, n.length() - ".class".length()))
              .sorted()
              .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<Class<?>> classes = new ArrayList<>();
    for (String name : names) {
      try {
        classes.add(Class.forName(pkg + "." + name, false, J.class.getClassLoader()));
      } catch (ClassNotFoundException e) {
        throw new IllegalStateException(e);
      }
    }
    if (!classes.contains(J.class)) {
      throw new IllegalStateException("the class listing missed the facade: " + dir);
    }
    return classes;
  }
}
