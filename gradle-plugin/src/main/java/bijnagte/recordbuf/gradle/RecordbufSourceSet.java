package bijnagte.recordbuf.gradle;

import javax.inject.Inject;
import org.gradle.api.Named;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ObjectFactory;

/**
 * The recordbuf settings of one Java source set, an element of {@code recordbuf.sourceSets}. The
 * plugin creates one for every source set of the project.
 *
 * <p>Each typed property defaults to the project-wide value on the {@code recordbuf} extension.
 * {@link #getOptions()} holds this source set's own raw options, which the generator receives after
 * the project-wide ones, so they win on a clash.
 */
public abstract class RecordbufSourceSet implements Named, GeneratorSettings {
  private final ConfigurableFileCollection srcDirs;

  /**
   * Creates the element; the plugin instantiates it through the container.
   *
   * @param objects creates the source directory collection
   */
  // Gradle injects the constructor of the class it generates from this one. The collection is not a
  // managed property because setSrcDirs would make Gradle treat it as a writable one.
  @SuppressWarnings("InjectOnConstructorOfAbstractClass")
  @Inject
  public RecordbufSourceSet(ObjectFactory objects) {
    this.srcDirs = objects.fileCollection();
  }

  /** The name of the Java source set this element configures. */
  @Override
  public abstract String getName();

  /**
   * The directories whose {@code .proto} files are generated; {@code src/<sourceSet>/proto} by
   * default. Each directory is its own import root. A directory that does not exist or holds no
   * {@code .proto} file is skipped.
   */
  public ConfigurableFileCollection getSrcDirs() {
    return srcDirs;
  }

  /**
   * Directories whose protos may be imported but are not generated. Jars and other dependencies go
   * on the source set's import configuration instead ({@code recordbufImport} for {@code main},
   * {@code <sourceSet>RecordbufImport} for the others).
   */
  public abstract ConfigurableFileCollection getIncludeDirs();

  /**
   * Adds proto source directories, resolved as {@code project.files(...)} would.
   *
   * @param dirs the directories to add
   */
  public void srcDir(Object... dirs) {
    srcDirs.from(dirs);
  }

  /**
   * Replaces the proto source directories, including the default.
   *
   * @param dirs the directories to use instead
   */
  public void setSrcDirs(Iterable<?> dirs) {
    srcDirs.setFrom(dirs);
  }

  /**
   * Adds include-only directories.
   *
   * @param dirs the directories to add
   */
  public void include(Object... dirs) {
    getIncludeDirs().from(dirs);
  }
}
