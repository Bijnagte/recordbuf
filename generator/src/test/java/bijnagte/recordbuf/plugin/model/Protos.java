package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.AnyProto;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.DurationProto;
import com.google.protobuf.EmptyProto;
import com.google.protobuf.FieldMaskProto;
import com.google.protobuf.StructProto;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.WrappersProto;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Makes files a test builds by hand valid, as protoc's always are: it imports the file of every
 * type a file refers to, well-known types included, puts the oneofs of proto3 {@code optional}
 * fields last, and gives an enum without values one.
 */
public final class Protos {

  private static final List<FileDescriptorProto> WELL_KNOWN =
      Stream.of(
              AnyProto.getDescriptor(),
              DurationProto.getDescriptor(),
              EmptyProto.getDescriptor(),
              FieldMaskProto.getDescriptor(),
              StructProto.getDescriptor(),
              TimestampProto.getDescriptor(),
              WrappersProto.getDescriptor())
          .map(FileDescriptor::toProto)
          .toList();

  private Protos() {}

  /**
   * Loads a file whose imports are in {@code table} or well-known. A type that none of them
   * declares gets an empty declaration, for a test that only cares about the reference.
   */
  public static ProtoFile load(FileTable table, String javaPackage, FileDescriptorProto file) {
    Map<String, FileDescriptorProto> files = new LinkedHashMap<>();
    dependencies(file, table, files);
    List<FileDescriptorProto> given =
        Stream.concat(files.values().stream(), Stream.of(file)).toList();
    List<FileDescriptorProto> valid =
        complete(Stream.concat(undeclared(given).stream(), given.stream()).toList());
    table.addAll(valid);
    FileDescriptorProto target =
        valid.stream().filter(f -> f.getName().equals(file.getName())).findFirst().orElseThrow();
    return new ModelLoader(table, javaPackage).load(target);
  }

  /** The files of {@code table} that declare what {@code file} and those files refer to. */
  private static void dependencies(
      FileDescriptorProto file, FileTable table, Map<String, FileDescriptorProto> found) {
    for (String type : references(file)) {
      String name = table.fileNameOf(type);
      FileDescriptorProto declaring = name == null ? null : table.byName(name);
      if (declaring != null
          && !declaring.getName().equals(file.getName())
          && found.putIfAbsent(declaring.getName(), declaring) == null) {
        dependencies(declaring, table, found);
      }
    }
  }

  /** A file for each type that is referred to but declared nowhere, with an empty declaration. */
  private static List<FileDescriptorProto> undeclared(List<FileDescriptorProto> files) {
    Set<String> declared = new LinkedHashSet<>();
    Stream.concat(WELL_KNOWN.stream(), files.stream())
        .forEach(f -> declared.addAll(declaredTypes(f)));
    Map<String, FileDescriptorProto> stubs = new LinkedHashMap<>();
    for (FileDescriptorProto file : files) {
      Set<String> enums = new LinkedHashSet<>();
      file.getMessageTypeList().forEach(m -> enumReferences(m, enums));
      for (String type : references(file)) {
        if (!declared.contains(type)) {
          int dot = type.lastIndexOf('.');
          String name = type.substring(dot + 1);
          FileDescriptorProto.Builder stub =
              FileDescriptorProto.newBuilder()
                  .setSyntax("proto3")
                  .setName("undeclared/" + type + ".proto")
                  .setPackage(dot < 0 ? file.getPackage() : type.substring(0, dot));
          if (enums.contains(type)) {
            stub.addEnumType(EnumDescriptorProto.newBuilder().setName(name));
          } else {
            stub.addMessageType(DescriptorProto.newBuilder().setName(name));
          }
          stubs.put(type, stub.build());
        }
      }
    }
    return List.copyOf(stubs.values());
  }

  private static void enumReferences(DescriptorProto message, Set<String> names) {
    message.getFieldList().stream()
        .filter(f -> f.getType() == FieldDescriptorProto.Type.TYPE_ENUM)
        .forEach(f -> names.add(withoutDot(f.getTypeName())));
    message.getNestedTypeList().forEach(m -> enumReferences(m, names));
  }

  /** The files, made valid, after the well-known ones they use. */
  public static List<FileDescriptorProto> complete(Collection<FileDescriptorProto> files) {
    Map<String, String> declaredIn = new LinkedHashMap<>();
    Stream.concat(WELL_KNOWN.stream(), files.stream())
        .forEach(f -> declaredTypes(f).forEach(type -> declaredIn.put(type, f.getName())));
    Set<String> given = new LinkedHashSet<>();
    files.forEach(f -> given.add(f.getName()));
    List<FileDescriptorProto> valid = new ArrayList<>();
    Set<String> wellKnown = new LinkedHashSet<>();
    for (FileDescriptorProto file : files) {
      Set<String> imports = new LinkedHashSet<>(file.getDependencyList());
      for (String type : references(file)) {
        String declaring = declaredIn.get(type);
        if (declaring != null && !declaring.equals(file.getName())) {
          imports.add(declaring);
        }
      }
      imports.stream().filter(name -> !given.contains(name)).forEach(wellKnown::add);
      FileDescriptorProto.Builder completed =
          file.toBuilder().clearDependency().addAllDependency(imports);
      completed.getMessageTypeBuilderList().forEach(Protos::complete);
      completed.getEnumTypeBuilderList().forEach(Protos::complete);
      valid.add(completed.build());
    }
    return Stream.concat(
            WELL_KNOWN.stream().filter(f -> wellKnown.contains(f.getName())), valid.stream())
        .toList();
  }

  private static void complete(DescriptorProto.Builder message) {
    message.getNestedTypeBuilderList().forEach(Protos::complete);
    message.getEnumTypeBuilderList().forEach(Protos::complete);
    Set<Integer> synthetic = new LinkedHashSet<>();
    message.getFieldList().stream()
        .filter(FieldDescriptorProto::getProto3Optional)
        .filter(FieldDescriptorProto::hasOneofIndex)
        .forEach(f -> synthetic.add(f.getOneofIndex()));
    List<Integer> order = new ArrayList<>();
    for (int i = 0; i < message.getOneofDeclCount(); i++) {
      if (!synthetic.contains(i)) {
        order.add(i);
      }
    }
    order.addAll(synthetic);
    List<OneofDescriptorProto> oneofs = List.copyOf(message.getOneofDeclList());
    message.clearOneofDecl();
    order.forEach(i -> message.addOneofDecl(oneofs.get(i)));
    for (FieldDescriptorProto.Builder field : message.getFieldBuilderList()) {
      if (field.hasOneofIndex()) {
        field.setOneofIndex(order.indexOf(field.getOneofIndex()));
      } else if (field.getProto3Optional()) {
        message.addOneofDecl(OneofDescriptorProto.newBuilder().setName("_" + field.getName()));
        field.setOneofIndex(message.getOneofDeclCount() - 1);
      }
    }
  }

  private static void complete(EnumDescriptorProto.Builder type) {
    if (type.getValueCount() == 0) {
      type.addValue(
          EnumValueDescriptorProto.newBuilder().setName(type.getName() + "_ZERO").setNumber(0));
    }
  }

  /** The full names, without the leading dot, of the types a file's fields and rpcs refer to. */
  private static Set<String> references(FileDescriptorProto file) {
    Set<String> names = new LinkedHashSet<>();
    file.getMessageTypeList().forEach(m -> references(m, names));
    file.getServiceList()
        .forEach(s ->
            s.getMethodList()
                .forEach(m -> {
                  names.add(withoutDot(m.getInputType()));
                  names.add(withoutDot(m.getOutputType()));
                }));
    return names;
  }

  private static void references(DescriptorProto message, Set<String> names) {
    message.getFieldList().stream()
        .filter(FieldDescriptorProto::hasTypeName)
        .forEach(f -> names.add(withoutDot(f.getTypeName())));
    message.getNestedTypeList().forEach(m -> references(m, names));
  }

  private static String withoutDot(String name) {
    return name.startsWith(".") ? name.substring(1) : name;
  }

  private static Set<String> declaredTypes(FileDescriptorProto file) {
    Set<String> names = new LinkedHashSet<>();
    String scope = file.getPackage().isEmpty() ? "" : file.getPackage() + ".";
    file.getEnumTypeList().forEach(e -> names.add(scope + e.getName()));
    file.getMessageTypeList().forEach(m -> declaredTypes(m, scope, names));
    return names;
  }

  private static void declaredTypes(DescriptorProto message, String scope, Set<String> names) {
    String name = scope + message.getName();
    names.add(name);
    message.getEnumTypeList().forEach(e -> names.add(name + "." + e.getName()));
    message.getNestedTypeList().forEach(m -> declaredTypes(m, name + ".", names));
  }
}
