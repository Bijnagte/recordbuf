package bijnagte.recordbuf.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;

/** Entry point of the {@code io.github.bijnagte.recordbuf} Gradle plugin. */
public class RecordbufPlugin implements Plugin<Project> {

  /**
   * Applies the plugin to a project. Registers nothing yet; the DSL, configurations and tasks
   * arrive in later units.
   *
   * @param project the project the plugin is applied to
   */
  @Override
  public void apply(Project project) {}
}
