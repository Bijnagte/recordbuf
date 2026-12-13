package bijnagte.recordbuf.gradle;

import org.gradle.api.Action;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.provider.Property;

/**
 * The {@code recordbuf} project extension: project-wide generator settings, which every source set
 * takes as its defaults, and the per-source-set settings in {@link #getSourceSets()}.
 */
public abstract class RecordbufExtension implements GeneratorSettings {

  /** Creates the extension; the plugin instantiates it. */
  public RecordbufExtension() {}

  /**
   * The version of {@code com.google.protobuf:protoc} the default {@code recordbufProtoc}
   * dependency resolves; defaults to the protobuf version this plugin was built with.
   */
  public abstract Property<String> getProtocVersion();

  /** One element per Java source set, created by the plugin, with that source set's settings. */
  public abstract NamedDomainObjectContainer<RecordbufSourceSet> getSourceSets();

  /**
   * Configures the per-source-set settings.
   *
   * @param action configures the container
   */
  public void sourceSets(Action<? super NamedDomainObjectContainer<RecordbufSourceSet>> action) {
    action.execute(getSourceSets());
  }
}
