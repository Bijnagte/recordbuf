package bijnagte.recordbuf.maven;

import java.io.File;
import java.util.List;
import javax.inject.Inject;
import org.apache.maven.model.Resource;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;

/**
 * Generates the test protos' records, codecs and resources, and adds them to the test compile
 * source roots and the test resources.
 */
@Mojo(
    name = "generate-test",
    defaultPhase = LifecyclePhase.GENERATE_TEST_SOURCES,
    requiresDependencyResolution = ResolutionScope.NONE,
    threadSafe = true)
public class GenerateTestMojo extends AbstractGenerateMojo {

  /** The proto source directories; each is its own import root. */
  @Parameter(defaultValue = "${project.basedir}/src/test/proto")
  private List<File> protoSourceDirectories;

  /** Where the generated {@code .java} files go. */
  @Parameter(defaultValue = "${project.build.directory}/generated-test-sources/recordbuf")
  private File javaOutputDirectory;

  /** Where every other generated file goes: schemas, native-image metadata and the like. */
  @Parameter(defaultValue = "${project.build.directory}/generated-test-resources/recordbuf")
  private File resourcesOutputDirectory;

  /** Where protobuf-java's classes go when the proto mode is not {@code direct}. */
  @Parameter(
      defaultValue = "${project.build.directory}/generated-test-sources/recordbuf-protobuf-java")
  private File protobufJavaOutputDirectory;

  /**
   * Creates the Mojo.
   *
   * @param repositorySystem injected by Maven
   */
  @Inject
  public GenerateTestMojo(RepositorySystem repositorySystem) {
    super(repositorySystem);
  }

  @Override
  List<File> protoSourceDirectories() {
    return protoSourceDirectories;
  }

  @Override
  File javaOutputDirectory() {
    return javaOutputDirectory;
  }

  @Override
  File resourcesOutputDirectory() {
    return resourcesOutputDirectory;
  }

  @Override
  File protobufJavaOutputDirectory() {
    return protobufJavaOutputDirectory;
  }

  @Override
  void addSourceRoot(MavenProject project, String path) {
    project.addTestCompileSourceRoot(path);
  }

  @Override
  void addResourceRoot(MavenProject project, Resource resource) {
    project.addTestResource(resource);
  }
}
