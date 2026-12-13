package bijnagte.recordbuf.gradle;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.workers.WorkAction;
import org.jspecify.annotations.Nullable;

/**
 * Runs the generator's {@code generate} command in the worker JVM through its embedded entry point,
 * {@code bijnagte.recordbuf.plugin.cli.Embedded.run(String[], PrintWriter, PrintWriter)}.
 *
 * <p>The entry point is looked up by name, so the plugin never compiles against the generator and
 * any generator version that has it works.
 */
public abstract class GenerateAction implements WorkAction<GenerateParameters> {
  private static final Logger LOGGER = Logging.getLogger(GenerateAction.class);

  static final String ENTRY_POINT_CLASS = "bijnagte.recordbuf.plugin.cli.Embedded";

  /** Creates the action; the worker API instantiates it. */
  public GenerateAction() {}

  @Override
  public void execute() {
    GenerateParameters p = getParameters();
    List<String> args =
        arguments(
            new ArrayList<>(p.getSourceDirs().getFiles()),
            new ArrayList<>(p.getIncludeDirs().getFiles()),
            p.getProtoc().get().getAsFile(),
            p.getJavaOutputDir().get().getAsFile(),
            p.getResourcesOutputDir().get().getAsFile(),
            p.getProtobufJavaOutputDir().isPresent()
                ? p.getProtobufJavaOutputDir().get().getAsFile()
                : null,
            p.getGeneratorFlags().get());
    MethodHandle run = entryPoint(p.getPluginVersion().get());
    StringWriter out = new StringWriter();
    StringWriter err = new StringWriter();
    int exit;
    try (PrintWriter outWriter = new PrintWriter(out);
        PrintWriter errWriter = new PrintWriter(err)) {
      exit = (int) run.invokeExact(args.toArray(new String[0]), outWriter, errWriter);
    } catch (Error | RuntimeException e) {
      throw e;
    } catch (Throwable e) {
      throw new GradleException("recordbuf: the generator failed: " + e, e);
    }
    if (!out.toString().isBlank()) {
      LOGGER.info(out.toString().strip());
    }
    if (exit != 0) {
      throw new GradleException(
          "recordbuf: generation failed (exit code " + exit + "):\n" + err.toString().strip());
    }
    if (!err.toString().isBlank()) {
      LOGGER.warn(err.toString().strip());
    }
  }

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
   * Finds {@code Embedded.run} on the worker's classpath.
   *
   * @param minimumVersion the generator version named in the failure message
   * @throws GradleException when the generator has no embedded entry point
   */
  static MethodHandle entryPoint(String minimumVersion) {
    try {
      Class<?> embedded =
          Class.forName(ENTRY_POINT_CLASS, true, GenerateAction.class.getClassLoader());
      return MethodHandles.publicLookup()
          .findStatic(
              embedded,
              "run",
              MethodType.methodType(
                  int.class, String[].class, PrintWriter.class, PrintWriter.class));
    } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
      throw new GradleException(
          "recordbuf: the generator on the recordbufGenerator configuration has no embedded entry"
              + " point ("
              + ENTRY_POINT_CLASS
              + ".run). This plugin needs recordbuf-generator "
              + minimumVersion
              + " or newer: remove the recordbufGenerator dependency to use that version, or"
              + " declare a newer one.",
          e);
    }
  }
}
