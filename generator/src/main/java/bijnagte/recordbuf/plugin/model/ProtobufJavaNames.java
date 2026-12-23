package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.JavaFeaturesProto;
import com.google.protobuf.JavaFeaturesProto.JavaFeatures.NestInFileClassFeature.NestInFileClass;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/** Where protoc's Java generator puts the class of a top-level message. */
final class ProtobufJavaNames {

  private ProtobufJavaNames() {}

  /**
   * The class of the file that {@code message} is nested in, or null when the message has a source
   * file of its own. Up to edition 2023 {@code java_multiple_files} decides that for all messages
   * of a file; from 2024 on they have their own, unless {@code nest_in_file_class} says otherwise.
   *
   * @param file the file, resolved with the known extensions ({@link ProtoOptions#resolve})
   */
  static @Nullable String fileClassOf(FileDescriptorProto file, DescriptorProto message) {
    boolean nested =
        file.getEdition().getNumber() >= Edition.EDITION_2024_VALUE
            ? message
                    .getOptions()
                    .getFeatures()
                    .getExtension(JavaFeaturesProto.java_)
                    .getNestInFileClass()
                == NestInFileClass.YES
            : !file.getOptions().getJavaMultipleFiles();
    return nested ? fileClass(file) : null;
  }

  /**
   * The name of the file's class: {@code java_outer_classname}, or the file's name in camel case.
   * The derived name ends in {@code Proto} from edition 2024 on, and before that in {@code
   * OuterClass} when a type of the file has it already.
   */
  private static String fileClass(FileDescriptorProto file) {
    if (!file.getOptions().getJavaOuterClassname().isBlank()) {
      return file.getOptions().getJavaOuterClassname();
    }
    String base = file.getName().substring(file.getName().lastIndexOf('/') + 1);
    String name =
        camel(
            base.endsWith(".proto") ? base.substring(0, base.length() - ".proto".length()) : base);
    if (file.getEdition().getNumber() >= Edition.EDITION_2024_VALUE) {
      return name + "Proto";
    }
    boolean taken =
        file.getEnumTypeList().stream().map(EnumDescriptorProto::getName).anyMatch(name::equals)
            || file.getServiceList().stream()
                .map(ServiceDescriptorProto::getName)
                .anyMatch(name::equals)
            || file.getMessageTypeList().stream()
                .flatMap(ProtobufJavaNames::typeNames)
                .anyMatch(name::equals);
    return taken ? name + "OuterClass" : name;
  }

  private static Stream<String> typeNames(DescriptorProto message) {
    return Stream.concat(
        Stream.of(message.getName()),
        Stream.concat(
            message.getEnumTypeList().stream().map(EnumDescriptorProto::getName),
            message.getNestedTypeList().stream().flatMap(ProtobufJavaNames::typeNames)));
  }

  /** Only ASCII letters and digits are kept; a letter after anything but a letter is upper case. */
  private static String camel(String name) {
    StringBuilder camel = new StringBuilder();
    boolean upper = true;
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (c >= 'a' && c <= 'z') {
        camel.append(upper ? Character.toUpperCase(c) : c);
        upper = false;
      } else if (c >= 'A' && c <= 'Z') {
        camel.append(c);
        upper = false;
      } else {
        if (c >= '0' && c <= '9') {
          camel.append(c);
        }
        upper = true;
      }
    }
    return camel.toString();
  }
}
