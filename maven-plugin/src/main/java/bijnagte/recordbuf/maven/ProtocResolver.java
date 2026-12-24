package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.apache.maven.plugin.MojoExecutionException;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;

/**
 * Resolves the protoc executable the generator runs: {@code com.google.protobuf:protoc} with the
 * classifier of the build machine, from the repositories Maven already uses.
 */
final class ProtocResolver {
  private ProtocResolver() {}

  /** The protoc artifact for a version and a platform classifier such as {@code osx-aarch_64}. */
  static Artifact artifact(String version, String classifier) {
    return new DefaultArtifact("com.google.protobuf", "protoc", classifier, "exe", version);
  }

  /**
   * Resolves the protoc executable into the local repository.
   *
   * @throws MojoExecutionException when it cannot be resolved
   */
  // Resolver 2.0 deprecates Artifact.getFile() in favour of getPath(), but the dependency is
  // provided: at runtime the host Maven supplies its own resolver, and Maven 3.9 (the minimum
  // this plugin supports) bundles resolver 1.9.x, which has no getPath(). Keep getFile() so the
  // plugin runs on Maven 3.9; drop the suppression when the minimum Maven rises to 4.0.
  @SuppressWarnings("deprecation")
  static File resolve(
      RepositorySystem system,
      RepositorySystemSession session,
      List<RemoteRepository> repositories,
      String version,
      String osName,
      String osArch)
      throws MojoExecutionException {
    Artifact artifact = artifact(version, Platforms.protocClassifier(osName, osArch));
    try {
      File file =
          system
              .resolveArtifact(session, new ArtifactRequest(artifact, repositories, null))
              .getArtifact()
              .getFile();
      if (file == null) {
        throw new MojoExecutionException("recordbuf: " + artifact + " resolved to no file");
      }
      return file;
    } catch (ArtifactResolutionException e) {
      throw new MojoExecutionException(
          "recordbuf: cannot resolve "
              + artifact
              + " from the build's repositories. Check the network and repositories, or set the"
              + " protoc parameter of the recordbuf plugin to a protoc executable: "
              + e.getMessage(),
          e);
    }
  }

  /**
   * Copies a resolved protoc into {@code dir}, keeping its modification time, and makes the copy
   * executable, because files in the local repository are not.
   */
  static File copyExecutable(File source, Path dir) throws IOException {
    Path target = dir.resolve(source.getName());
    Files.createDirectories(dir);
    // Attributes too: the copy keeps the source's modification time, so a build can tell a changed
    // protoc from one that was only copied again.
    Files.copy(
        source.toPath(),
        target,
        StandardCopyOption.REPLACE_EXISTING,
        StandardCopyOption.COPY_ATTRIBUTES);
    if (!target.toFile().setExecutable(true)) {
      throw new IOException("recordbuf: cannot make " + target + " executable");
    }
    return target.toFile();
  }
}
