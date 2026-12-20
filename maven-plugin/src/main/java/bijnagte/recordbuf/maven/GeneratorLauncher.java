package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * Builds what the forked generator JVM needs: the {@code generate} command line and the JVM
 * arguments the generator declares.
 *
 * <p>The generator runs through its embedded entry point, {@code
 * bijnagte.recordbuf.plugin.cli.Embedded.run}, which is looked up by name so the plugin never
 * compiles against the generator.
 */
final class GeneratorLauncher {
  /** The generator resource that lists the JVM arguments its JVM needs, one per line. */
  static final String JVM_ARGS_RESOURCE = "META-INF/recordbuf/jvm.args";

  /** The class that holds the embedded entry point. */
  static final String ENTRY_POINT_CLASS = "bijnagte.recordbuf.plugin.cli.Embedded";

  private GeneratorLauncher() {}

  /**
   * The {@code generate} command line: options first, then the proto source directories after
   * {@code --}, each of which the CLI treats as its own include root.
   */
  static List<String> arguments(
      List<File> sourceDirs,
      List<File> includeDirs,
      File protoc,
      File javaOut,
      File resourcesOut,
      @Nullable File protobufJavaOut,
      List<String> generatorFlags) {
    List<String> args = new ArrayList<>();
    args.add("generate");
    for (File include : includeDirs) {
      args.add("-I");
      args.add(include.getAbsolutePath());
    }
    args.add("--protoc");
    args.add(protoc.getAbsolutePath());
    args.add("--out");
    args.add(javaOut.getAbsolutePath());
    args.add("--resources-out");
    args.add(resourcesOut.getAbsolutePath());
    if (protobufJavaOut != null) {
      args.add("--protobuf-java-out");
      args.add(protobufJavaOut.getAbsolutePath());
    }
    args.addAll(generatorFlags);
    args.add("--");
    for (File dir : sourceDirs) {
      args.add(dir.getAbsolutePath());
    }
    return args;
  }

  /**
   * The JVM arguments the generator's {@value #JVM_ARGS_RESOURCE} resource lists; empty when no
   * classpath entry has it.
   */
  static List<String> jvmArgs(Collection<File> classpath) throws IOException {
    for (File entry : classpath) {
      String text = null;
      if (entry.isDirectory()) {
        Path resource = entry.toPath().resolve(JVM_ARGS_RESOURCE);
        if (Files.isRegularFile(resource)) {
          text = Files.readString(resource, StandardCharsets.UTF_8);
        }
      } else if (entry.isFile()) {
        try (ZipFile zip = new ZipFile(entry)) {
          ZipEntry resource = zip.getEntry(JVM_ARGS_RESOURCE);
          if (resource != null) {
            try (InputStream in = zip.getInputStream(resource)) {
              text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
          }
        }
      }
      if (text != null) {
        return text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
      }
    }
    return List.of();
  }
}
