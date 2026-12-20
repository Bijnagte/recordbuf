package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.repository.RemoteRepository;
import org.jspecify.annotations.Nullable;

/**
 * Generates one set of protos (main or test): resolves protoc, runs the recordbuf generator on a
 * forked JVM, and registers the generated sources and resources on the project.
 *
 * <p>The output directories are deleted before every run, so outputs of deleted protos disappear.
 */
abstract class AbstractGenerateMojo extends AbstractMojo {
  /**
   * The project property the plugin sets to the protoc executable it runs, so later steps of the
   * build (an exec step, a test) can run the same one.
   */
  static final String PROTOC_EXECUTABLE_PROPERTY = "recordbuf.protoc.executable";

  private static final String PLUGIN_PROPERTIES = "/META-INF/recordbuf/plugin.properties";

  private final RepositorySystem repositorySystem;

  @Parameter(defaultValue = "${project}", readonly = true, required = true)
  private MavenProject project;

  @Parameter(defaultValue = "${plugin}", readonly = true, required = true)
  private PluginDescriptor plugin;

  @Parameter(defaultValue = "${repositorySystemSession}", readonly = true, required = true)
  private RepositorySystemSession repositorySession;

  @Parameter(defaultValue = "${project.remoteProjectRepositories}", readonly = true)
  private List<RemoteRepository> repositories;

  /** Skips generation. */
  @Parameter(property = "recordbuf.skip", defaultValue = "false")
  private boolean skip;

  /** Include-only directories: imported, not generated. One that does not exist is skipped. */
  @Parameter private @Nullable List<File> includeDirectories;

  /**
   * The protoc executable. By default {@code com.google.protobuf:protoc} is resolved for this
   * machine from the build's repositories.
   */
  @Parameter(property = "recordbuf.protoc")
  private @Nullable File protoc;

  /** The version of {@code com.google.protobuf:protoc} to resolve; defaults to the pinned one. */
  @Parameter(property = "recordbuf.protocVersion")
  private @Nullable String protocVersion;

  /** The Java executable the generator runs on; defaults to the JVM running Maven. */
  @Parameter(property = "recordbuf.java")
  private @Nullable File javaExecutable;

  /** The generator's cache directory ({@code recordbuf.cache.dir} of the forked JVM). */
  @Parameter(property = "recordbuf.cache.dir")
  private @Nullable File cacheDirectory;

  /** The Avro bridge ({@code --avro}). */
  @Parameter(property = "recordbuf.avro")
  private @Nullable Boolean avro;

  /** Avro logical types for format fields ({@code --avro-logical-types}). */
  @Parameter(property = "recordbuf.avroLogicalTypes")
  private @Nullable Boolean avroLogicalTypes;

  /** Native Avro output instead of wrapper classes ({@code --avro-native}). */
  @Parameter(property = "recordbuf.avroNative")
  private @Nullable Boolean avroNative;

  /** The GraphQL bridge ({@code --graphql}). */
  @Parameter(property = "recordbuf.graphql")
  private @Nullable Boolean graphql;

  /** Java types the GraphQL bridge leaves as {@code String}, joined with {@code +}. */
  @Parameter(property = "recordbuf.graphqlPlainTypes")
  private @Nullable String graphqlPlainTypes;

  /** gRPC stubs for files that declare a service ({@code --grpc}). */
  @Parameter(property = "recordbuf.grpc")
  private @Nullable Boolean grpc;

  /** The JSON Schema bridge ({@code --jsonschema}). */
  @Parameter(property = "recordbuf.jsonSchema")
  private @Nullable Boolean jsonSchema;

  /** The JSON Schema specification version ({@code --jsonschema-version}). */
  @Parameter(property = "recordbuf.jsonSchemaVersion")
  private @Nullable String jsonSchemaVersion;

  /** Shapes the Jackson surface for Micronaut Serialization ({@code --micronaut-serde}). */
  @Parameter(property = "recordbuf.micronautSerde")
  private @Nullable Boolean micronautSerde;

  /** GraalVM native-image metadata for the generated classes ({@code --native-image}). */
  @Parameter(property = "recordbuf.nativeImage")
  private @Nullable Boolean nativeImage;

  /** A suffix appended to every generated Java package ({@code --package-suffix}). */
  @Parameter(property = "recordbuf.packageSuffix")
  private @Nullable String packageSuffix;

  /** The prefix of generated view interface names. */
  @Parameter(property = "recordbuf.viewPrefix")
  private @Nullable String viewPrefix;

  /** The suffix of generated view interface names. */
  @Parameter(property = "recordbuf.viewSuffix")
  private @Nullable String viewSuffix;

  /** Also generates protobuf-java's classes for the protos in the same run. Off when unset. */
  @Parameter(property = "recordbuf.protobufJava", defaultValue = "false")
  private boolean protobufJava;

  /**
   * Raw {@code key=value} plugin parameters for keys the typed parameters do not cover. A raw
   * option wins over a typed parameter with the same key.
   */
  @Parameter private @Nullable List<String> options;

  /** Creates the Mojo; Maven injects the repository system. */
  AbstractGenerateMojo(RepositorySystem repositorySystem) {
    this.repositorySystem = repositorySystem;
  }

  /** The proto source directories of this execution. */
  abstract List<File> protoSourceDirectories();

  /** Where the generated {@code .java} files go. */
  abstract File javaOutputDirectory();

  /** Where every other generated file goes. */
  abstract File resourcesOutputDirectory();

  /** Where protobuf-java's classes go when {@code protobufJava} is on. */
  abstract File protobufJavaOutputDirectory();

  /** Adds a generated Java source root to the project. */
  abstract void addSourceRoot(MavenProject project, String path);

  /** Adds a generated resource root to the project. */
  abstract void addResourceRoot(MavenProject project, Resource resource);

  @Override
  public void execute() throws MojoExecutionException {
    if (skip) {
      getLog().info("recordbuf: skipped");
      return;
    }
    try {
      generate();
    } catch (IOException e) {
      throw new MojoExecutionException("recordbuf: " + e.getMessage(), e);
    }
  }

  private void generate() throws IOException, MojoExecutionException {
    File javaOut = javaOutputDirectory();
    File resourcesOut = resourcesOutputDirectory();
    File protobufJavaOut = protobufJava ? protobufJavaOutputDirectory() : null;
    List<File> outputs = new ArrayList<>(List.of(javaOut, resourcesOut));
    if (protobufJavaOut != null) {
      outputs.add(protobufJavaOut);
    }
    // A deleted proto must not leave its generated files behind, also when no proto is left.
    for (File output : outputs) {
      deleteTree(output.toPath());
      Files.createDirectories(output.toPath());
    }

    List<File> sourceRoots = ProtoRoots.protoRoots(protoSourceDirectories());
    if (sourceRoots.isEmpty()) {
      getLog().info("recordbuf: no .proto files in " + protoSourceDirectories() + ", skipped");
      return;
    }
    List<File> includeRoots =
        ProtoRoots.existingDirectories(includeDirectories != null ? includeDirectories : List.of());
    ProtoRoots.checkRoots(sourceRoots, includeRoots);

    File javaCommand = java();
    JavaVersions.require(
        javaExecutable == null
            ? Runtime.version().feature()
            : JavaVersions.featureVersion(javaCommand, project.getBasedir()),
        javaCommand);

    File protocExecutable = protocExecutable();
    List<File> generatorClasspath = generatorClasspath();
    List<String> jvmArgs = GeneratorLauncher.jvmArgs(generatorClasspath);
    List<File> classpath = new ArrayList<>();
    classpath.add(pluginJar());
    classpath.addAll(generatorClasspath);

    List<String> flags = settings().flags();
    List<String> args =
        GeneratorLauncher.arguments(
            sourceRoots,
            includeRoots,
            protocExecutable,
            javaOut,
            resourcesOut,
            protobufJavaOut,
            flags);
    List<String> command =
        GeneratorLauncher.command(javaCommand, jvmArgs, classpath, cacheDirectory, args);
    getLog().debug("recordbuf: " + command);
    GeneratorLauncher.Result result = GeneratorLauncher.execute(command, project.getBasedir());
    if (result.exitCode() != 0) {
      throw new MojoExecutionException(failureMessage(result));
    }
    if (!result.output().isBlank()) {
      getLog().info(result.output().strip());
    }

    addSourceRoot(project, javaOut.getAbsolutePath());
    if (protobufJavaOut != null) {
      addSourceRoot(project, protobufJavaOut.getAbsolutePath());
    }
    Resource resources = new Resource();
    resources.setDirectory(resourcesOut.getAbsolutePath());
    addResourceRoot(project, resources);
  }

  private static String failureMessage(GeneratorLauncher.Result result) {
    if (result.exitCode() == ForkMain.NO_ENTRY_POINT) {
      return "recordbuf: the generator has no embedded entry point ("
          + GeneratorLauncher.ENTRY_POINT_CLASS
          + ".run). This plugin needs recordbuf-generator "
          + pluginProperty("version")
          + " or newer: remove the recordbuf-generator dependency of the plugin to use that"
          + " version, or declare a newer one.\n"
          + result.output().strip();
    }
    return "recordbuf: generation failed (exit code "
        + result.exitCode()
        + "):\n"
        + result.output().strip();
  }

  private GeneratorSettings settings() {
    return new GeneratorSettings(
        avro,
        avroLogicalTypes,
        avroNative,
        graphql,
        graphqlPlainTypes,
        grpc,
        jsonSchema,
        jsonSchemaVersion,
        micronautSerde,
        nativeImage,
        packageSuffix,
        viewPrefix,
        viewSuffix,
        options != null ? options : List.of());
  }

  private File protocExecutable() throws IOException, MojoExecutionException {
    File source = protoc;
    if (source == null) {
      source =
          ProtocResolver.resolve(
              repositorySystem,
              repositorySession,
              repositories,
              protocVersion != null ? protocVersion : pluginProperty("protocVersion"),
              System.getProperty("os.name", ""),
              System.getProperty("os.arch", ""));
    }
    File executable =
        ProtocResolver.copyExecutable(
            source, Path.of(project.getBuild().getDirectory(), "recordbuf", "protoc"));
    // For the rest of the build: an exec step can run the protoc the generator uses.
    project.getProperties().setProperty(PROTOC_EXECUTABLE_PROPERTY, executable.getAbsolutePath());
    return executable;
  }

  /** The plugin's dependencies: the generator and what it needs, in the plugin's own order. */
  private List<File> generatorClasspath() throws MojoExecutionException {
    List<File> files = new ArrayList<>();
    for (Artifact artifact : plugin.getArtifacts()) {
      File file = artifact.getFile();
      if (file != null) {
        files.add(file);
      }
    }
    if (files.isEmpty()) {
      throw new MojoExecutionException(
          "recordbuf: the plugin resolved no generator; check that its dependency"
              + " io.github.bijnagte.recordbuf:recordbuf-generator:"
              + pluginVersion()
              + " can be resolved from the build's repositories");
    }
    return files;
  }

  private static File pluginJar() throws MojoExecutionException {
    try {
      return new File(
          AbstractGenerateMojo.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    } catch (URISyntaxException e) {
      throw new MojoExecutionException("recordbuf: cannot locate the plugin jar", e);
    }
  }

  private File java() {
    File configured = javaExecutable;
    return configured != null ? configured : new File(System.getProperty("java.home"), "bin/java");
  }

  private static String pluginVersion() {
    return pluginProperty("version");
  }

  private static String pluginProperty(String name) {
    Properties properties = new Properties();
    try (InputStream in = AbstractGenerateMojo.class.getResourceAsStream(PLUGIN_PROPERTIES)) {
      if (in == null) {
        throw new IllegalStateException("recordbuf: " + PLUGIN_PROPERTIES + " is missing");
      }
      properties.load(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return properties.getProperty(name);
  }

  private static void deleteTree(Path root) throws IOException {
    if (!Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      for (Path path : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
        Files.delete(path);
      }
    }
  }
}
