package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.model.Build;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;

/**
 * Keeps the plugin from deleting files it did not write: every run deletes its output directories
 * first.
 */
final class OutputDirectories {
  private OutputDirectories() {}

  /**
   * Fails when emptying an output directory would delete something of the user's: the project, its
   * build directory, or a directory of protos, sources or resources. An output inside a source
   * directory is refused too, because it could be a package of hand-written code. What is in the
   * build directory is generated, so a source or resource directory there is not protected.
   *
   * @param protoDirectories the proto source and include directories
   * @throws MojoExecutionException naming the output and what it would delete
   */
  static void check(List<File> outputs, MavenProject project, List<File> protoDirectories)
      throws IOException, MojoExecutionException {
    Build build = project.getBuild();
    Path buildDirectory = real(new File(build.getDirectory()));
    List<Path> sources = new ArrayList<>();
    for (String source :
        Stream.of(
                build.getSourceDirectory(),
                build.getTestSourceDirectory(),
                build.getScriptSourceDirectory())
            .filter(s -> s != null)
            .toList()) {
      sources.add(real(new File(source)));
    }
    List<Path> kept = new ArrayList<>(sources);
    for (Resource resource :
        Stream.concat(build.getResources().stream(), build.getTestResources().stream()).toList()) {
      kept.add(real(new File(resource.getDirectory())));
    }
    kept.removeIf(path -> path.startsWith(buildDirectory));
    kept.add(real(project.getBasedir()));
    kept.add(buildDirectory);
    for (File protos : protoDirectories) {
      kept.add(real(protos));
    }

    for (File output : outputs) {
      Path path = real(output);
      for (Path keep : kept) {
        if (keep.startsWith(path)) {
          throw refused(output, keep);
        }
      }
      for (Path source : sources) {
        if (path.startsWith(source) && !path.startsWith(buildDirectory)) {
          throw refused(output, source);
        }
      }
    }
  }

  private static MojoExecutionException refused(File output, Path kept) {
    return new MojoExecutionException(
        "recordbuf: "
            + output
            + " cannot be an output directory: every run deletes its output directories first, and"
            + " this one overlaps "
            + kept
            + ". Use a directory that holds nothing else, such as one in the build directory.");
  }

  /** The path with links resolved, also when its last directories do not exist yet. */
  private static Path real(File file) throws IOException {
    Path path = file.toPath().toAbsolutePath().normalize();
    Path existing = path;
    while (!Files.exists(existing)) {
      Path parent = existing.getParent();
      if (parent == null) {
        return path;
      }
      existing = parent;
    }
    return existing.toRealPath().resolve(existing.relativize(path)).normalize();
  }
}
