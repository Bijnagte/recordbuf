package bijnagte.recordbuf.fixture.golden.format;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.DescriptorValidationException;
import com.google.protobuf.Descriptors.EnumDescriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.Parser;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The protobuf-java reference for tests that name no generated protobuf-java class: messages built
 * and parsed dynamically from the descriptor set of the fixture protos, which the build writes from
 * the same {@code .proto} files the records are generated from ({@code reference/fixtures.dsc} on
 * the test classpath). A test names a message by its proto full name, for example {@code
 * bijnagte.recordbuf.fixture.view.Item}, so it compiles and runs in both fixture modules, and the
 * direct module needs no protobuf-java generated message class.
 */
public final class ReferenceMessages {

  private static final String RESOURCE = "/reference/fixtures.dsc";

  private static final Map<String, Descriptor> MESSAGES = load();

  private ReferenceMessages() {}

  /** The reference descriptor of the message with the proto full name {@code name}. */
  public static Descriptor descriptor(String name) {
    return Objects.requireNonNull(MESSAGES.get(name), () -> "no reference message " + name);
  }

  /** Parses {@code wire} as the message {@code name}; the way protobuf-java parses it. */
  public static DynamicMessage parse(String name, byte[] wire)
      throws InvalidProtocolBufferException {
    return DynamicMessage.parseFrom(descriptor(name), wire);
  }

  /** The protobuf-java parser of the message {@code name}. */
  public static Parser<DynamicMessage> parser(String name) {
    return DynamicMessage.getDefaultInstance(descriptor(name)).getParserForType();
  }

  /** A builder of the message {@code name}. */
  public static Builder builder(String name) {
    return new Builder(DynamicMessage.newBuilder(descriptor(name)));
  }

  /** The entries of the map field {@code field} of {@code message}, in wire order. */
  public static Map<Object, Object> mapField(Message message, String field) {
    FieldDescriptor descriptor = message.getDescriptorForType().findFieldByName(field);
    Map<Object, Object> entries = new LinkedHashMap<>();
    for (Object entry : (List<?>) message.getField(descriptor)) {
      Message entryMessage = (Message) entry;
      Descriptor entryType = entryMessage.getDescriptorForType();
      entries.put(
          entryMessage.getField(entryType.findFieldByName("key")),
          entryMessage.getField(entryType.findFieldByName("value")));
    }
    return entries;
  }

  /** The value of the field {@code field} of {@code message}. */
  public static Object get(Message message, String field) {
    return message.getField(message.getDescriptorForType().findFieldByName(field));
  }

  private static Map<String, Descriptor> load() {
    try (InputStream in = ReferenceMessages.class.getResourceAsStream(RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException(
            RESOURCE
                + " is not on the test classpath: the build writes it from the fixture protos");
      }
      Map<String, FileDescriptorProto> byName = new HashMap<>();
      for (FileDescriptorProto file : FileDescriptorSet.parseFrom(in).getFileList()) {
        byName.put(file.getName(), file);
      }
      Map<String, FileDescriptor> built = new HashMap<>();
      Map<String, Descriptor> messages = new HashMap<>();
      for (String file : byName.keySet()) {
        collect(file, byName, built, messages);
      }
      return messages;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static FileDescriptor collect(
      String file,
      Map<String, FileDescriptorProto> byName,
      Map<String, FileDescriptor> built,
      Map<String, Descriptor> messages) {
    FileDescriptor existing = built.get(file);
    if (existing != null) {
      return existing;
    }
    FileDescriptorProto proto = byName.get(file);
    List<FileDescriptor> dependencies = new ArrayList<>();
    for (String dependency : proto.getDependencyList()) {
      dependencies.add(collect(dependency, byName, built, messages));
    }
    try {
      FileDescriptor descriptor =
          FileDescriptor.buildFrom(proto, dependencies.toArray(FileDescriptor[]::new));
      built.put(file, descriptor);
      descriptor.getMessageTypes().forEach(m -> index(m, messages));
      return descriptor;
    } catch (DescriptorValidationException e) {
      throw new IllegalStateException("bad reference descriptor " + file, e);
    }
  }

  private static void index(Descriptor message, Map<String, Descriptor> messages) {
    messages.put(message.getFullName(), message);
    message.getNestedTypes().forEach(m -> index(m, messages));
  }

  /**
   * A fluent builder of a reference message that finds fields by name and coerces the value to the
   * field's type: an enum by its constant name, an enum by its number (also one no constant has), a
   * message from a {@link Builder} or {@link Message}.
   */
  public static final class Builder {

    private final DynamicMessage.Builder delegate;

    private Builder(DynamicMessage.Builder delegate) {
      this.delegate = delegate;
    }

    /** Sets the singular field {@code field}. */
    public Builder set(String field, Object value) {
      FieldDescriptor descriptor = field(field);
      delegate.setField(descriptor, coerce(descriptor, value));
      return this;
    }

    /** Adds {@code value} to the repeated field {@code field}. */
    public Builder add(String field, Object value) {
      FieldDescriptor descriptor = field(field);
      delegate.addRepeatedField(descriptor, coerce(descriptor, value));
      return this;
    }

    /** Puts one entry into the map field {@code field}. */
    public Builder put(String field, Object key, Object value) {
      FieldDescriptor descriptor = field(field);
      Descriptor entryType = descriptor.getMessageType();
      DynamicMessage.Builder entry = DynamicMessage.newBuilder(entryType);
      FieldDescriptor keyField = entryType.findFieldByName("key");
      FieldDescriptor valueField = entryType.findFieldByName("value");
      entry.setField(keyField, coerce(keyField, key));
      entry.setField(valueField, coerce(valueField, value));
      delegate.addRepeatedField(descriptor, entry.build());
      return this;
    }

    /** The message built so far. */
    public DynamicMessage build() {
      return delegate.build();
    }

    private FieldDescriptor field(String name) {
      return Objects.requireNonNull(
          delegate.getDescriptorForType().findFieldByName(name),
          () -> delegate.getDescriptorForType().getFullName() + " has no field " + name);
    }

    private static Object coerce(FieldDescriptor field, Object value) {
      if (value instanceof Builder nested) {
        return nested.build();
      }
      if (value instanceof String name && field.getType() == FieldDescriptor.Type.ENUM) {
        EnumDescriptor type = field.getEnumType();
        return Objects.requireNonNull(
            type.findValueByName(name), () -> type.getFullName() + " has no constant " + name);
      }
      if (value instanceof Integer number && field.getType() == FieldDescriptor.Type.ENUM) {
        // A number no constant has, which an open enum still carries.
        return field.getEnumType().findValueByNumberCreatingIfUnknown(number);
      }
      return value;
    }
  }
}
