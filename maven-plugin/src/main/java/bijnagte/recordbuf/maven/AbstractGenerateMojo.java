package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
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

  private static final String CLAIMED_OUTPUTS = "recordbuf.claimedOutputs";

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

  @Parameter(defaultValue = "${session}", readonly = true, required = true)
  private MavenSession session;

  @Parameter(defaultValue = "${mojoExecution}", readonly = true, required = true)
  private MojoExecution mojoExecution;

  /** Skips generation. */
  @Parameter(property = "recordbuf.skip", defaultValue = "false")
  private boolean skip;

  /** Generates even when nothing the last run read has changed. */
  @Parameter(property = "recordbuf.force", defaultValue = "false")
  private boolean force;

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

  /**
   * Avro output mode: {@code direct} (the default) for wrapper classes, or {@code native} for
   * SpecificCompiler classes and converters ({@code --avro-mode}).
   */
  @Parameter(property = "recordbuf.avroMode")
  private @Nullable String avroMode;

  /** The GraphQL bridge ({@code --graphql}). */
  @Parameter(property = "recordbuf.graphql")
  private @Nullable Boolean graphql;

  /** Java types the GraphQL bridge leaves as {@code String}, joined with {@code +}. */
  @Parameter(property = "recordbuf.graphqlPlainTypes")
  private @Nullable String graphqlPlainTypes;

  /** gRPC stubs for files that declare a service ({@code --grpc}). */
  @Parameter(property = "recordbuf.grpc")
  private @Nullable Boolean grpc;

  /**
   * The Jackson code of the records and enums ({@code --jackson}), on by default. A file's {@code
   * recordbuf.jackson} option overrides it.
   */
  @Parameter(property = "recordbuf.jackson")
  private @Nullable Boolean jackson;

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

  /**
   * Proto output mode: {@code direct} (the default) for records and the recordbuf codec, {@code
   * native} for records, protobuf-java classes and an adapter, or {@code both} for all of them
   * ({@code --proto-mode}). A mode other than {@code direct} also registers the protobuf-java
   * output directory.
   */
  @Parameter(property = "recordbuf.protoMode")
  private @Nullable String protoMode;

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

  /** Where protobuf-java's classes go when the proto mode is not {@code direct}. */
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
    checkRetiredParameters();
    validateModes();
    File javaOut = javaOutputDirectory();
    File resourcesOut = resourcesOutputDirectory();
    // A location only: the proto mode decides whether protobuf-java classes are generated, so
    // the directory is registered when the effective mode is not direct.
    File protobufJavaOut =
        GeneratorSettings.needsProtobufJava(protoMode) ? protobufJavaOutputDirectory() : null;
    List<File> outputs = new ArrayList<>(List.of(javaOut, resourcesOut));
    if (protobufJavaOut != null) {
      outputs.add(protobufJavaOut);
    }
    List<File> includes = includeDirectories != null ? includeDirectories : List.of();
    if (claim(outputs, mojoExecution.getGoal() + "@" + mojoExecution.getExecutionId())) {
      List<File> protoDirectories = new ArrayList<>(protoSourceDirectories());
      protoDirectories.addAll(includes);
      OutputDirectories.check(outputs, project, protoDirectories);
    }
    Path stateFile = stateFile(javaOut);

    List<File> sourceRoots = ProtoRoots.protoRoots(protoSourceDirectories());
    if (sourceRoots.isEmpty()) {
      // A deleted proto must not leave its generated files behind, also when no proto is left.
      reset(outputs, stateFile);
      getLog().info("recordbuf: no .proto files in " + protoSourceDirectories() + ", skipped");
      return;
    }
    List<File> includeRoots = ProtoRoots.existingDirectories(includes);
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

    List<String> args =
        GeneratorLauncher.arguments(
            sourceRoots,
            includeRoots,
            protocExecutable,
            javaOut,
            resourcesOut,
            protobufJavaOut,
            settings().flags());
    List<String> command =
        GeneratorLauncher.command(javaCommand, jvmArgs, classpath, cacheDirectory, args);
    getLog().debug("recordbuf: " + command);

    // The command holds the settings and the output directories; the rest is what it reads.
    String fingerprint =
        new Fingerprint()
            .strings(command)
            .protos(sourceRoots)
            .protos(includeRoots)
            .tools(classpath)
            .tools(List.of(protocExecutable))
            .hash();
    if (!force && upToDate(stateFile, fingerprint, outputs)) {
      getLog().info("recordbuf: up to date, nothing generated");
    } else {
      reset(outputs, stateFile);
      GeneratorLauncher.Result result = GeneratorLauncher.execute(command, project.getBasedir());
      if (result.exitCode() != 0) {
        throw new MojoExecutionException(failureMessage(result));
      }
      if (!result.output().isBlank()) {
        getLog().info(result.output().strip());
      }
      if (!result.error().isBlank()) {
        getLog().warn(result.error().strip());
      }
      Files.createDirectories(stateFile.getParent());
      Files.writeString(
          stateFile, fingerprint + "\n" + outputListing(outputs), StandardCharsets.UTF_8);
    }

    addSourceRoot(project, javaOut.getAbsolutePath());
    if (protobufJavaOut != null) {
      addSourceRoot(project, protobufJavaOut.getAbsolutePath());
    }
    Resource resources = new Resource();
    resources.setDirectory(resourcesOut.getAbsolutePath());
    addResourceRoot(project, resources);
  }

  /**
   * Fails when a retired parameter is still set, naming its replacement. The retired parameters are
   * not in the descriptor, so Maven would only warn that they are unknown and ignore them; the raw
   * POM configuration (which Maven never strips) and the command-line properties are checked
   * instead.
   */
  private void checkRetiredParameters() throws MojoExecutionException {
    if (session != null) {
      checkRetiredUserProperties(session.getUserProperties());
    }
    for (Plugin plugin : configuredPlugins()) {
      checkRetiredConfiguration(plugin.getConfiguration());
      for (PluginExecution execution : plugin.getExecutions()) {
        checkRetiredConfiguration(execution.getConfiguration());
      }
    }
  }

  /** The recordbuf plugin definitions of the effective project, build and plugin management. */
  private List<Plugin> configuredPlugins() {
    List<Plugin> plugins = new ArrayList<>();
    for (Plugin candidate : project.getBuildPlugins()) {
      if (isThisPlugin(candidate)) {
        plugins.add(candidate);
      }
    }
    if (project.getPluginManagement() != null) {
      for (Plugin candidate : project.getPluginManagement().getPlugins()) {
        if (isThisPlugin(candidate)) {
          plugins.add(candidate);
        }
      }
    }
    return plugins;
  }

  private boolean isThisPlugin(Plugin candidate) {
    return plugin.getGroupId().equals(candidate.getGroupId())
        && plugin.getArtifactId().equals(candidate.getArtifactId());
  }

  /**
   * Fails when a raw configuration element sets a retired parameter, naming its replacement. The
   * model declares a configuration as {@code Object}; only an {@code Xpp3Dom} can hold elements.
   */
  static void checkRetiredConfiguration(@Nullable Object configuration)
      throws MojoExecutionException {
    if (!(configuration instanceof Xpp3Dom dom)) {
      return;
    }
    for (Xpp3Dom child : dom.getChildren()) {
      switch (child.getName()) {
        case "avroNative" ->
            throw new MojoExecutionException(
                "recordbuf: avroNative is no longer supported; use avroMode (\"direct\" or"
                    + " \"native\") instead");
        case "protobufJava" ->
            throw new MojoExecutionException(
                "recordbuf: protobufJava is no longer supported; use protoMode (\"direct\","
                    + " \"native\" or \"both\") instead");
        default -> {
          // Not a retired parameter.
        }
      }
    }
  }

  /** Fails when a command-line property still sets a retired parameter, naming its replacement. */
  static void checkRetiredUserProperties(Properties userProperties) throws MojoExecutionException {
    if (userProperties.containsKey("recordbuf.avroNative")) {
      throw new MojoExecutionException(
          "recordbuf: recordbuf.avroNative is no longer supported; use recordbuf.avroMode"
              + " (\"direct\" or \"native\") instead");
    }
    if (userProperties.containsKey("recordbuf.protobufJava")) {
      throw new MojoExecutionException(
          "recordbuf: recordbuf.protobufJava is no longer supported; use recordbuf.protoMode"
              + " (\"direct\", \"native\" or \"both\") instead");
    }
  }

  /** Validates the mode parameters, failing the build naming the allowed values. */
  private void validateModes() throws MojoExecutionException {
    try {
      if (avroMode != null) {
        GeneratorSettings.validateAvroMode(avroMode);
      }
      if (protoMode != null) {
        GeneratorSettings.validateProtoMode(protoMode);
      }
    } catch (IllegalArgumentException e) {
      throw new MojoExecutionException(e.getMessage(), e);
    }
  }

  /**
   * Fails when another execution of this plugin in the project already writes to one of the
   * directories: each run deletes its output first, so the second would erase the first's files.
   * The same execution can run again in one build, as in {@code mvn compile test} or when another
   * plugin forks the lifecycle, and finds its own output up to date.
   *
   * @param owner the goal and id of this execution
   * @return whether this is the first run of the execution. A later one finds its own outputs among
   *     the project's resources
   */
  @SuppressWarnings({"unchecked", "rawtypes"})
  private boolean claim(List<File> outputs, String owner) throws MojoExecutionException {
    Map context = getPluginContext();
    if (outputs.stream().map(File::getAbsolutePath).distinct().count() < outputs.size()) {
      throw new MojoExecutionException(
          "recordbuf: javaOutputDirectory, resourcesOutputDirectory and"
              + " protobufJavaOutputDirectory must be different directories: "
              + outputs);
    }
    if (context == null) {
      return true;
    }
    Map<String, String> owners =
        (Map<String, String>)
            context.computeIfAbsent(CLAIMED_OUTPUTS, k -> new HashMap<String, String>());
    boolean first = false;
    for (File output : outputs) {
      String other = owners.putIfAbsent(output.getAbsolutePath(), owner);
      first |= other == null;
      if (other != null && !other.equals(owner)) {
        throw new MojoExecutionException(
            "recordbuf: another execution of the recordbuf plugin in this project ("
                + other
                + ") already writes to "
                + output
                + ". Each execution deletes its output directories before it runs, so give this"
                + " execution its own javaOutputDirectory, resourcesOutputDirectory and"
                + " protobufJavaOutputDirectory.");
      }
    }
    return first;
  }

  /** Where this execution remembers what its last run read, named for its output directory. */
  private Path stateFile(File javaOut) {
    String name = Integer.toHexString(javaOut.getAbsolutePath().hashCode()) + ".fingerprint";
    return Path.of(project.getBuild().getDirectory(), "recordbuf", "state", name);
  }

  /**
   * Whether the last run read exactly this, and every file it wrote is still there with the size it
   * had.
   */
  private static boolean upToDate(Path stateFile, String fingerprint, List<File> outputs)
      throws IOException {
    if (!Files.isRegularFile(stateFile)) {
      return false;
    }
    String state = Files.readString(stateFile, StandardCharsets.UTF_8);
    String expected = fingerprint + "\n";
    // A run that wrote nothing is not remembered as up to date: there is nothing to vouch for it.
    return state.startsWith(expected)
        && state.length() > expected.length()
        && state.equals(expected + outputListing(outputs));
  }

  /** The files under the output directories with their sizes, one per line, in a fixed order. */
  private static String outputListing(List<File> outputs) throws IOException {
    StringBuilder listing = new StringBuilder();
    for (File output : outputs) {
      Path base = output.toPath();
      if (!Files.isDirectory(base)) {
        continue;
      }
      List<Path> files;
      try (Stream<Path> walk = Files.walk(base)) {
        files = walk.filter(Files::isRegularFile).sorted().toList();
      }
      for (Path file : files) {
        listing.append(file).append('\t').append(Files.size(file)).append('\n');
      }
    }
    return listing.toString();
  }

  /** Empties the output directories and forgets the last run. */
  private static void reset(List<File> outputs, Path stateFile) throws IOException {
    Files.deleteIfExists(stateFile);
    for (File output : outputs) {
      deleteTree(output.toPath());
      Files.createDirectories(output.toPath());
    }
  }

  private static String failureMessage(GeneratorLauncher.Result result) {
    String details = (result.error() + result.output()).strip();
    if (result.exitCode() == ForkMain.NO_ENTRY_POINT) {
      return "recordbuf: the generator has no embedded entry point ("
          + GeneratorLauncher.ENTRY_POINT_CLASS
          + ".run). This plugin needs recordbuf-generator "
          + pluginProperty("version")
          + " or newer: remove the recordbuf-generator dependency of the plugin to use that"
          + " version, or declare a newer one.\n"
          + details;
    }
    return "recordbuf: generation failed (exit code " + result.exitCode() + "):\n" + details;
  }

  private GeneratorSettings settings() {
    return new GeneratorSettings(
        avro,
        avroLogicalTypes,
        avroMode,
        graphql,
        graphqlPlainTypes,
        grpc,
        jackson,
        jsonSchema,
        jsonSchemaVersion,
        micronautSerde,
        nativeImage,
        packageSuffix,
        protoMode,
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
