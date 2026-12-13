package bijnagte.recordbuf.gradle;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.workers.WorkParameters;

/** What {@link GenerateAction} needs to run the generator's {@code generate} command once. */
public interface GenerateParameters extends WorkParameters {

  /** The proto source directories to generate: each exists and holds a {@code .proto} file. */
  ConfigurableFileCollection getSourceDirs();

  /** The existing include-only directories. */
  ConfigurableFileCollection getIncludeDirs();

  /** The executable protoc copy. */
  RegularFileProperty getProtoc();

  /** Where the generated {@code .java} files go. */
  DirectoryProperty getJavaOutputDir();

  /** Where every other generated file goes. */
  DirectoryProperty getResourcesOutputDir();

  /** Where protobuf-java's classes go; unset when they are not generated. */
  DirectoryProperty getProtobufJavaOutputDir();

  /** The generator option flags, from the typed settings and the raw options. */
  ListProperty<String> getGeneratorFlags();

  /**
   * This plugin's version, named as the minimum generator version when the entry point is missing.
   */
  Property<String> getPluginVersion();
}
