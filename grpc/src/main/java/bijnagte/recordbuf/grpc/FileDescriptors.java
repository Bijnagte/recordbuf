package bijnagte.recordbuf.grpc;

import com.google.protobuf.AnyProto;
import com.google.protobuf.ApiProto;
import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.Descriptors.DescriptorValidationException;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.DurationProto;
import com.google.protobuf.EmptyProto;
import com.google.protobuf.FieldMaskProto;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.JavaFeaturesProto;
import com.google.protobuf.SourceContextProto;
import com.google.protobuf.StructProto;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.TypeProto;
import com.google.protobuf.WrappersProto;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * The protobuf {@link FileDescriptor}s of generated gRPC services, built at runtime from the
 * descriptors the generator embeds.
 *
 * <p>A generated service embeds a {@code FileDescriptorSet} of its own {@code .proto} file and
 * every file it imports, dependencies first, as ISO-8859-1 string chunks. The {@code
 * google/protobuf/*.proto} files are not embedded: they come from protobuf-java. Each file is built
 * once per class loader and shared by name, so two services that import the same file see the same
 * {@link FileDescriptor} instance, which keeps reflection's index from meeting two descriptors with
 * one name.
 */
public final class FileDescriptors {

  /** Files already built, by name. Guarded by the class lock. */
  private static final Map<String, FileDescriptor> BUILT = new HashMap<>();

  /**
   * The well-known files protobuf-java ships, by name, resolved lazily. {@code JavaFeaturesProto}
   * is named in a lambda, not a method reference: a method reference loads its class here, and
   * protobuf-java 3 does not have that one.
   */
  private static final Map<String, Supplier<FileDescriptor>> BUILTINS =
      Map.ofEntries(
          Map.entry("google/protobuf/any.proto", AnyProto::getDescriptor),
          Map.entry("google/protobuf/api.proto", ApiProto::getDescriptor),
          Map.entry("google/protobuf/descriptor.proto", DescriptorProtos::getDescriptor),
          Map.entry("google/protobuf/duration.proto", DurationProto::getDescriptor),
          Map.entry("google/protobuf/empty.proto", EmptyProto::getDescriptor),
          Map.entry("google/protobuf/field_mask.proto", FieldMaskProto::getDescriptor),
          Map.entry("google/protobuf/java_features.proto", () -> JavaFeaturesProto.getDescriptor()),
          Map.entry("google/protobuf/source_context.proto", SourceContextProto::getDescriptor),
          Map.entry("google/protobuf/struct.proto", StructProto::getDescriptor),
          Map.entry("google/protobuf/timestamp.proto", TimestampProto::getDescriptor),
          Map.entry("google/protobuf/type.proto", TypeProto::getDescriptor),
          Map.entry("google/protobuf/wrappers.proto", WrappersProto::getDescriptor));

  private FileDescriptors() {}

  /**
   * The embedded descriptor of one {@code .proto} file. Nothing is parsed until {@link
   * Source#get()} is first called.
   *
   * @param fileName the name of the file the source describes, such as {@code
   *     petstore/v1/petstore.proto}
   * @param chunks the ISO-8859-1 string chunks of a serialized {@code FileDescriptorSet} holding
   *     the file and its non-well-known imports, dependencies first
   * @return the source
   */
  public static Source source(String fileName, String... chunks) {
    return new Source(fileName, String.join("", chunks));
  }

  /** A lazily built {@link FileDescriptor} for one embedded file. */
  public static final class Source {

    private final String fileName;
    private final String data;
    private volatile @Nullable FileDescriptor descriptor;

    private Source(String fileName, String data) {
      this.fileName = Objects.requireNonNull(fileName, "fileName");
      this.data = data;
    }

    /**
     * The name of the file this source describes.
     *
     * @return the file name
     */
    public String fileName() {
      return fileName;
    }

    /**
     * The file's descriptor, built on first use.
     *
     * @return the descriptor
     * @throws IllegalStateException if the embedded data is not a valid descriptor set, or names a
     *     dependency it does not embed
     */
    public FileDescriptor get() {
      FileDescriptor built = descriptor;
      if (built == null) {
        built = build(fileName, data);
        descriptor = built;
      }
      return built;
    }
  }

  private static synchronized FileDescriptor build(String fileName, String data) {
    FileDescriptor existing = BUILT.get(fileName);
    if (existing != null) {
      return existing;
    }
    FileDescriptorSet set;
    try {
      set = FileDescriptorSet.parseFrom(data.getBytes(StandardCharsets.ISO_8859_1));
    } catch (InvalidProtocolBufferException e) {
      throw new IllegalStateException("the embedded descriptor of " + fileName + " is corrupt", e);
    }
    for (FileDescriptorProto file : set.getFileList()) {
      if (BUILT.containsKey(file.getName())) {
        continue;
      }
      try {
        BUILT.put(file.getName(), FileDescriptor.buildFrom(file, dependencies(file)));
      } catch (DescriptorValidationException e) {
        throw new IllegalStateException(
            "the embedded descriptor of " + file.getName() + " does not build", e);
      }
    }
    FileDescriptor built = BUILT.get(fileName);
    if (built == null) {
      throw new IllegalStateException(
          "the embedded descriptor set of " + fileName + " does not contain it");
    }
    return built;
  }

  private static FileDescriptor[] dependencies(FileDescriptorProto file) {
    List<String> names = file.getDependencyList();
    FileDescriptor[] deps = new FileDescriptor[names.size()];
    for (int i = 0; i < deps.length; i++) {
      String name = names.get(i);
      FileDescriptor dep = BUILT.get(name);
      if (dep == null) {
        Supplier<FileDescriptor> builtin = BUILTINS.get(name);
        if (builtin == null) {
          throw new IllegalStateException(
              file.getName()
                  + " imports "
                  + name
                  + ", which is neither embedded nor a protobuf-java well-known file");
        }
        dep = builtin.get();
      }
      deps[i] = dep;
    }
    return deps;
  }
}
