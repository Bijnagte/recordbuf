package bijnagte.recordbuf.gradle;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.GradleException;
import org.gradle.api.NamedDomainObjectProvider;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Bundling;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.Usage;
import org.gradle.api.file.ArchiveOperations;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.DuplicatesStrategy;
import org.gradle.api.file.FileCollection;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;

/**
 * Entry point of the {@code io.github.bijnagte.recordbuf} Gradle plugin.
 *
 * <p>Adds the {@code recordbuf} extension and the {@code recordbufGenerator} and {@code
 * recordbufProtoc} configurations. With the {@code java} plugin, every source set gets a {@code
 * generate<SourceSet>Recordbuf} task (main: {@code generateRecordbuf}), an import configuration
 * ({@code recordbufImport}, {@code <sourceSet>RecordbufImport}), and the task's outputs as Java
 * sources and resources.
 */
public abstract class RecordbufPlugin implements Plugin<Project> {
  /** The configuration that holds the generator jar and its runtime dependencies. */
  public static final String GENERATOR_CONFIGURATION = "recordbufGenerator";

  /** The configuration that holds the protoc executable. */
  public static final String PROTOC_CONFIGURATION = "recordbufProtoc";

  /** The plugin's own version and protobuf version, written into a resource when it is built. */
  private static final String PLUGIN_PROPERTIES = "/META-INF/recordbuf/plugin.properties";

  /**
   * The Java version the generator runs on, matched exactly: a Gradle toolchain spec has no "this
   * version or newer".
   */
  private static final int GENERATOR_JAVA_VERSION = 25;

  /** Creates the plugin; Gradle instantiates it. */
  public RecordbufPlugin() {}

  /** Archive operations, injected. */
  // Gradle implements an abstract @Inject getter with the service.
  @SuppressWarnings("JavaxInjectOnAbstractMethod")
  @Inject
  protected abstract ArchiveOperations getArchiveOperations();

  /**
   * Applies the plugin to a project.
   *
   * @param project the project the plugin is applied to
   */
  @Override
  public void apply(Project project) {
    Properties plugin = pluginProperties();
    String version = plugin.getProperty("version");
    RecordbufExtension extension =
        project.getExtensions().create("recordbuf", RecordbufExtension.class);
    extension.getProtocVersion().convention(plugin.getProperty("protocVersion"));

    ObjectFactory objects = project.getObjects();
    DependencyHandler dependencies = project.getDependencies();
    ProviderFactory providers = project.getProviders();
    NamedDomainObjectProvider<Configuration> generator =
        project
            .getConfigurations()
            .register(
                GENERATOR_CONFIGURATION,
                c -> {
                  resolvableOnly(c);
                  c.setDescription("The recordbuf generator and its runtime dependencies.");
                  c.attributes(a -> {
                    runtimeJar(a, objects);
                    a.attribute(
                        Bundling.BUNDLING_ATTRIBUTE,
                        objects.named(Bundling.class, Bundling.EXTERNAL));
                  });
                  c.defaultDependencies(d ->
                      d.add(
                          dependencies.create(
                              "io.github.bijnagte.recordbuf:recordbuf-generator:" + version)));
                });
    NamedDomainObjectProvider<Configuration> protoc =
        project
            .getConfigurations()
            .register(
                PROTOC_CONFIGURATION,
                c -> {
                  resolvableOnly(c);
                  c.setDescription("The protoc executable the recordbuf generator runs.");
                  c.defaultDependencies(d ->
                      d.add(
                          dependencies.create(
                              "com.google.protobuf:protoc:"
                                  + extension.getProtocVersion().get()
                                  + ":"
                                  + Platforms.protocClassifier(
                                      providers.systemProperty("os.name").getOrElse(""),
                                      providers.systemProperty("os.arch").getOrElse(""))
                                  + "@exe")));
                });

    project
        .getPluginManager()
        .withPlugin(
            "java",
            java -> {
              JavaToolchainService toolchains =
                  project.getExtensions().getByType(JavaToolchainService.class);
              Provider<JavaLauncher> launcher =
                  toolchains.launcherFor(spec ->
                      spec.getLanguageVersion()
                          .set(JavaLanguageVersion.of(GENERATOR_JAVA_VERSION)));
              project
                  .getExtensions()
                  .getByType(JavaPluginExtension.class)
                  .getSourceSets()
                  .all(sourceSet ->
                      configureSourceSet(
                          project, extension, sourceSet, generator, protoc, launcher, version));
            });
  }

  private void configureSourceSet(
      Project project,
      RecordbufExtension extension,
      SourceSet sourceSet,
      NamedDomainObjectProvider<Configuration> generator,
      NamedDomainObjectProvider<Configuration> protoc,
      Provider<JavaLauncher> launcher,
      String version) {
    String name = sourceSet.getName();
    RecordbufSourceSet settings = extension.getSourceSets().maybeCreate(name);
    settings.getSrcDirs().from("src/" + name + "/proto");
    inheritSettings(settings, extension);

    ObjectFactory objects = project.getObjects();
    NamedDomainObjectProvider<Configuration> imports =
        project
            .getConfigurations()
            .register(
                sourceSet.getTaskName(null, "recordbufImport"),
                c -> {
                  resolvableOnly(c);
                  c.setDescription(
                      "Jars or directories whose protos the "
                          + name
                          + " protos may import; they are not generated.");
                  c.attributes(a -> runtimeJar(a, objects));
                });
    DirectoryProperty buildDir = project.getLayout().getBuildDirectory();
    ArchiveOperations archives = getArchiveOperations();
    TaskProvider<Sync> extractImports =
        project
            .getTasks()
            .register(
                sourceSet.getTaskName("extract", "recordbufImports"),
                Sync.class,
                t -> {
                  t.setDescription("Extracts the protos of the " + name + " import configuration.");
                  t.from(
                      imports
                          .flatMap(Configuration::getElements)
                          .map(elements ->
                              elements.stream()
                                  .map(e -> {
                                    File file = e.getAsFile();
                                    return file.isDirectory() ? file : archives.zipTree(file);
                                  })
                                  .collect(Collectors.toList())));
                  t.include("**/*.proto");
                  // Two import jars may hold the same path; the first one on the configuration
                  // wins.
                  t.setDuplicatesStrategy(DuplicatesStrategy.EXCLUDE);
                  t.setIncludeEmptyDirs(false);
                  t.into(buildDir.dir("recordbuf/imports/" + name));
                });

    File userHome = project.getGradle().getGradleUserHomeDir();
    TaskProvider<RecordbufGenerate> generate =
        project
            .getTasks()
            .register(
                sourceSet.getTaskName("generate", "recordbuf"),
                RecordbufGenerate.class,
                t -> {
                  t.setGroup("recordbuf");
                  t.setDescription("Generates recordbuf sources for the " + name + " protos.");
                  t.getProtoSourceDirs().from(settings.getSrcDirs());
                  t.getIncludeDirs().from(settings.getIncludeDirs(), extractImports);
                  generatorFlags(t.getGeneratorFlags(), settings, extension.getOptions());
                  t.getProtoc().from(resolvedLeniently(protoc));
                  t.getGeneratorClasspath().from(resolvedLeniently(generator));
                  t.getJavaLauncher().convention(launcher);
                  t.getRecordbufCacheDir().set(new File(userHome, "caches/recordbuf"));
                  t.getPluginVersion().set(version);
                  t.getJavaOutputDir()
                      .set(buildDir.dir("generated/sources/recordbuf/" + name + "/java"));
                  t.getResourcesOutputDir()
                      .set(buildDir.dir("generated/resources/recordbuf/" + name));
                  Provider<Directory> protobufJavaDir =
                      buildDir.dir("generated/sources/recordbuf/" + name + "/protobuf-java");
                  // A location only: the proto mode decides whether protobuf-java classes are
                  // generated, so the directory is wired when the effective mode is not direct.
                  t.getProtobufJavaOutputDir()
                      .set(
                          settings
                              .getProtoMode()
                              .flatMap(mode ->
                                  needsProtobufJava(mode)
                                      ? protobufJavaDir
                                      : objects.directoryProperty()));
                });

    sourceSet.getJava().srcDir(generate.flatMap(RecordbufGenerate::getJavaOutputDir));
    // Only when the effective proto mode is not direct. A Callable, because mapping the task's
    // optional output property would read it before the task has run; the returned provider
    // carries the task dependency.
    Callable<Object> protobufJavaSources =
        () ->
            needsProtobufJava(settings.getProtoMode().getOrElse("direct"))
                ? generate.flatMap(RecordbufGenerate::getProtobufJavaOutputDir)
                : List.of();
    sourceSet.getJava().srcDir(protobufJavaSources);
    sourceSet.getResources().srcDir(generate.flatMap(RecordbufGenerate::getResourcesOutputDir));
  }

  /**
   * The files of a configuration, with a dependency that cannot be resolved left out instead of
   * failing the resolution. The configuration cache resolves every task's file collections when it
   * stores the task graph, also those of a task that is skipped for having no protos; failing there
   * would break a build that never needs the generator. {@link RecordbufGenerate} checks the files
   * when it runs.
   */
  private static Provider<FileCollection> resolvedLeniently(
      NamedDomainObjectProvider<Configuration> configuration) {
    return configuration.map(c -> c.getIncoming().artifactView(v -> v.setLenient(true)).getFiles());
  }

  /** A source set's typed settings default to the project-wide ones. */
  private static void inheritSettings(GeneratorSettings settings, GeneratorSettings project) {
    settings.getAvro().convention(project.getAvro());
    settings.getAvroLogicalTypes().convention(project.getAvroLogicalTypes());
    settings.getAvroMode().convention(project.getAvroMode());
    settings.getGraphql().convention(project.getGraphql());
    settings.getGraphqlPlainTypes().convention(project.getGraphqlPlainTypes());
    settings.getGrpc().convention(project.getGrpc());
    settings.getJackson().convention(project.getJackson());
    settings.getJsonSchema().convention(project.getJsonSchema());
    settings.getJsonSchemaVersion().convention(project.getJsonSchemaVersion());
    settings.getMicronautSerde().convention(project.getMicronautSerde());
    settings.getNativeImage().convention(project.getNativeImage());
    settings.getPackageSuffix().convention(project.getPackageSuffix());
    settings.getProtoMode().convention(project.getProtoMode());
    settings.getViewPrefix().convention(project.getViewPrefix());
    settings.getViewSuffix().convention(project.getViewSuffix());
  }

  /**
   * The CLI flags for a source set's settings: each set typed property as its flag, then the view
   * naming, the project-wide raw options and the source set's own as {@code --opt}, so a later key
   * wins. An unset property adds nothing.
   */
  static void generatorFlags(
      ListProperty<String> flags, GeneratorSettings settings, ListProperty<String> projectOptions) {
    flags.addAll(flag("--avro", settings.getAvro()));
    flags.addAll(flag("--avro-logical-types", settings.getAvroLogicalTypes()));
    flags.addAll(avroModeFlag(settings.getAvroMode()));
    flags.addAll(flag("--graphql", settings.getGraphql()));
    flags.addAll(flag("--graphql-plain-types", settings.getGraphqlPlainTypes()));
    flags.addAll(flag("--grpc", settings.getGrpc()));
    flags.addAll(flag("--jackson", settings.getJackson()));
    flags.addAll(flag("--jsonschema", settings.getJsonSchema()));
    flags.addAll(flag("--jsonschema-version", settings.getJsonSchemaVersion()));
    flags.addAll(flag("--micronaut-serde", settings.getMicronautSerde()));
    flags.addAll(flag("--native-image", settings.getNativeImage()));
    flags.addAll(flag("--package-suffix", settings.getPackageSuffix()));
    flags.addAll(protoModeFlag(settings.getProtoMode()));
    flags.addAll(
        settings.getViewPrefix().map(v -> List.of("--opt", "view_prefix=" + v)).orElse(List.of()));
    flags.addAll(
        settings.getViewSuffix().map(v -> List.of("--opt", "view_suffix=" + v)).orElse(List.of()));
    flags.addAll(projectOptions.map(RecordbufPlugin::rawOptions));
    flags.addAll(settings.getOptions().map(RecordbufPlugin::rawOptions));
  }

  private static Provider<List<String>> flag(String name, Provider<?> value) {
    return value.map(v -> List.of(name + "=" + v)).orElse(List.of());
  }

  private static Provider<List<String>> avroModeFlag(Provider<String> mode) {
    return mode.map(m -> List.of("--avro-mode=" + validateAvroMode(m))).orElse(List.of());
  }

  private static Provider<List<String>> protoModeFlag(Provider<String> mode) {
    return mode.map(m -> List.of("--proto-mode=" + validateProtoMode(m))).orElse(List.of());
  }

  /** The normalized {@code avroMode}, or a failure naming the allowed values. */
  static String validateAvroMode(String mode) {
    return switch (mode.toLowerCase(Locale.ROOT)) {
      case "direct", "native" -> mode.toLowerCase(Locale.ROOT);
      default ->
          throw new GradleException(
              "recordbuf: avroMode has value \"" + mode + "\"; use direct or native");
    };
  }

  /** The normalized {@code protoMode}, or a failure naming the allowed values. */
  static String validateProtoMode(String mode) {
    return switch (mode.toLowerCase(Locale.ROOT)) {
      case "direct", "native", "both" -> mode.toLowerCase(Locale.ROOT);
      default ->
          throw new GradleException(
              "recordbuf: protoMode has value \"" + mode + "\"; use direct, native or both");
    };
  }

  /** Whether a proto mode emits protobuf-java classes, so their output directory is wired. */
  static boolean needsProtobufJava(String mode) {
    return !validateProtoMode(mode).equals("direct");
  }

  private static List<String> rawOptions(List<String> options) {
    return options.stream().flatMap(o -> Stream.of("--opt", o)).toList();
  }

  private static void resolvableOnly(Configuration configuration) {
    configuration.setCanBeConsumed(false);
    configuration.setCanBeResolved(true);
  }

  private static void runtimeJar(AttributeContainer attributes, ObjectFactory objects) {
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.class, Usage.JAVA_RUNTIME));
    attributes.attribute(
        Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.LIBRARY));
    attributes.attribute(
        LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
        objects.named(LibraryElements.class, LibraryElements.JAR));
  }

  private static Properties pluginProperties() {
    Properties properties = new Properties();
    try (InputStream in = RecordbufPlugin.class.getResourceAsStream(PLUGIN_PROPERTIES)) {
      if (in == null) {
        throw new IllegalStateException("recordbuf: " + PLUGIN_PROPERTIES + " is missing");
      }
      properties.load(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return properties;
  }
}
