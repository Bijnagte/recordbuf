package bijnagte.recordbuf.gradle;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.FileTree;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.workers.WorkQueue;
import org.gradle.workers.WorkerExecutor;

/**
 * Generates one source set's records, codecs and resources by running the recordbuf generator in a
 * process-isolated worker on a Java 25 toolchain.
 *
 * <p>The output directories are deleted before every run, so outputs of deleted protos disappear.
 */
@CacheableTask
public abstract class RecordbufGenerate extends DefaultTask {

  /** Creates the task; Gradle instantiates it. */
  public RecordbufGenerate() {}

  /** The worker API, injected. */
  // Gradle implements an abstract @Inject getter with the service.
  @SuppressWarnings("JavaxInjectOnAbstractMethod")
  @Inject
  protected abstract WorkerExecutor getWorkerExecutor();

  /** File operations, injected. */
  @SuppressWarnings("JavaxInjectOnAbstractMethod")
  @Inject
  protected abstract FileSystemOperations getFileSystemOperations();

  /**
   * The proto source directories. Each is its own import root; one that does not exist or holds no
   * {@code .proto} file is skipped. A regular file is an error when the task runs.
   */
  @Internal
  public abstract ConfigurableFileCollection getProtoSourceDirs();

  /** The {@code .proto} files under the source directories; the task is skipped when empty. */
  @InputFiles
  @SkipWhenEmpty
  @IgnoreEmptyDirectories
  @PathSensitive(PathSensitivity.RELATIVE)
  public FileTree getProtoFiles() {
    return getProtoSourceDirs().getAsFileTree().matching(p -> p.include("**/*.proto"));
  }

  /** Include-only directories: imported, not generated. One that does not exist is skipped. */
  @InputFiles
  @IgnoreEmptyDirectories
  @PathSensitive(PathSensitivity.RELATIVE)
  public abstract ConfigurableFileCollection getIncludeDirs();

  /** The generator's option flags, as passed to its {@code generate} command. */
  @Input
  public abstract ListProperty<String> getGeneratorFlags();

  /** The protoc executable: exactly one file. */
  @InputFiles
  @PathSensitive(PathSensitivity.NONE)
  public abstract ConfigurableFileCollection getProtoc();

  /** The generator jar and its runtime dependencies. */
  @Classpath
  public abstract ConfigurableFileCollection getGeneratorClasspath();

  /** The Java 25 runtime the generator runs on (an exact toolchain match, not "25 or newer"). */
  @Nested
  public abstract Property<JavaLauncher> getJavaLauncher();

  /**
   * recordbuf's directory in the Gradle user home: the generator's cache directory and the home of
   * the content-hashed generator classpath copies.
   */
  @Internal
  public abstract DirectoryProperty getRecordbufCacheDir();

  /**
   * This plugin's version, named as the minimum generator version when the entry point is missing.
   */
  @Internal
  public abstract Property<String> getPluginVersion();

  /** Where the generated {@code .java} files go. */
  @OutputDirectory
  public abstract DirectoryProperty getJavaOutputDir();

  /** Where every other generated file goes: schemas, native-image metadata and the like. */
  @OutputDirectory
  public abstract DirectoryProperty getResourcesOutputDir();

  /** Where protobuf-java's classes go; when unset, they are not generated. */
  @Optional
  @OutputDirectory
  public abstract DirectoryProperty getProtobufJavaOutputDir();

  /** Runs the generator. */
  @TaskAction
  public void generate() throws IOException {
    List<File> outputs = new ArrayList<>();
    outputs.add(getJavaOutputDir().get().getAsFile());
    outputs.add(getResourcesOutputDir().get().getAsFile());
    if (getProtobufJavaOutputDir().isPresent()) {
      outputs.add(getProtobufJavaOutputDir().get().getAsFile());
    }
    getFileSystemOperations().delete(spec -> spec.delete(outputs));
    for (File output : outputs) {
      Files.createDirectories(output.toPath());
    }

    if (getProtoc().getFiles().size() != 1) {
      throw new GradleException(
          "recordbuf: the recordbufProtoc configuration must resolve to exactly one file but was "
              + getProtoc().getFiles()
              + "; check that its protoc dependency can be resolved from the project's"
              + " repositories (`gradle dependencies --configuration recordbufProtoc` shows the"
              + " resolution error)");
    }
    if (getGeneratorClasspath().isEmpty()) {
      throw new GradleException(
          "recordbuf: the recordbufGenerator configuration resolved to no files; check that its"
              + " dependency (by default io.github.bijnagte.recordbuf:recordbuf-generator:"
              + getPluginVersion().get()
              + ") can be resolved from the project's repositories (`gradle dependencies"
              + " --configuration recordbufGenerator` shows the resolution error)");
    }
    // Files in Gradle's caches are not executable, so protoc runs from a copy.
    Path protoc = copyExecutable(getProtoc().getSingleFile().toPath(), getTemporaryDir().toPath());
    Path cacheDir = getRecordbufCacheDir().get().getAsFile().toPath();
    List<File> classpath =
        GeneratorClasspath.copyByContentHash(
            getGeneratorClasspath().getFiles(), cacheDir.resolve("generator-classpath"));
    List<String> jvmArgs = GeneratorClasspath.jvmArgs(classpath);
    File java = getJavaLauncher().get().getExecutablePath().getAsFile();
    List<File> sourceRoots = protoRoots(getProtoSourceDirs().getFiles());
    List<File> includeRoots = existingDirectories(getIncludeDirs().getFiles());
    checkRoots(sourceRoots, includeRoots);

    WorkQueue queue =
        getWorkerExecutor()
            .processIsolation(spec -> {
              spec.getClasspath().from(classpath);
              spec.forkOptions(fork -> {
                fork.setExecutable(java);
                fork.jvmArgs(jvmArgs);
                fork.systemProperty("recordbuf.cache.dir", cacheDir.toString());
              });
            });
    queue.submit(
        GenerateAction.class,
        parameters -> {
          parameters.getSourceDirs().from(sourceRoots);
          parameters.getIncludeDirs().from(includeRoots);
          parameters.getProtoc().set(protoc.toFile());
          parameters.getJavaOutputDir().set(getJavaOutputDir());
          parameters.getResourcesOutputDir().set(getResourcesOutputDir());
          parameters.getProtobufJavaOutputDir().set(getProtobufJavaOutputDir());
          parameters.getGeneratorFlags().set(getGeneratorFlags());
          parameters.getPluginVersion().set(getPluginVersion());
        });
  }

  /**
   * The directories that exist and hold at least one {@code .proto} file, in order.
   *
   * @throws GradleException when an entry is a regular file: proto sources are directories
   */
  static List<File> protoRoots(Collection<File> sourceDirs) throws IOException {
    for (File source : sourceDirs) {
      if (source.isFile()) {
        throw new GradleException("recordbuf proto sources must be directories: " + source);
      }
    }
    List<File> roots = new ArrayList<>();
    for (File dir : existingDirectories(sourceDirs)) {
      try (Stream<Path> walk = Files.walk(dir.toPath())) {
        if (walk.anyMatch(p -> Files.isRegularFile(p) && p.toString().endsWith(".proto"))) {
          roots.add(dir);
        }
      }
    }
    return roots;
  }

  /**
   * Fails when the proto roots overlap: one root inside another (or the same directory twice), or
   * one relative {@code .proto} path under two roots. The generator collapses nested roots and
   * keeps the first file with a given name, so either case would silently change descriptor names
   * or which file is generated.
   *
   * @throws GradleException naming the overlapping roots
   */
  static void checkRoots(List<File> sourceRoots, List<File> includeRoots) throws IOException {
    List<Path> roots = new ArrayList<>();
    for (File root : sourceRoots) {
      roots.add(root.toPath().toAbsolutePath().normalize());
    }
    for (File root : includeRoots) {
      roots.add(root.toPath().toAbsolutePath().normalize());
    }
    for (int i = 0; i < roots.size(); i++) {
      for (int j = 0; j < roots.size(); j++) {
        if (i != j && roots.get(i).startsWith(roots.get(j))) {
          throw new GradleException(
              "recordbuf: proto roots must not overlap: "
                  + roots.get(i)
                  + " is inside "
                  + roots.get(j));
        }
      }
    }
    Map<String, Path> seen = new HashMap<>();
    for (Path root : roots) {
      for (String relative : protoFiles(root)) {
        Path first = seen.putIfAbsent(relative, root);
        if (first != null) {
          throw new GradleException(
              "recordbuf: "
                  + relative
                  + " is in both "
                  + first
                  + " and "
                  + root
                  + "; protoc would use only the first");
        }
      }
    }
  }

  private static List<String> protoFiles(Path root) throws IOException {
    try (Stream<Path> walk = Files.walk(root)) {
      return walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".proto"))
          .map(p -> root.relativize(p).toString().replace(File.separatorChar, '/'))
          .sorted()
          .toList();
    }
  }

  private static List<File> existingDirectories(Collection<File> dirs) {
    return dirs.stream().filter(File::isDirectory).toList();
  }

  private static Path copyExecutable(Path source, Path dir) throws IOException {
    Path target = dir.resolve("protoc").resolve(source.getFileName().toString());
    Files.createDirectories(target.getParent());
    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
    if (!target.toFile().setExecutable(true)) {
      throw new IOException("recordbuf: cannot make " + target + " executable");
    }
    return target;
  }
}
