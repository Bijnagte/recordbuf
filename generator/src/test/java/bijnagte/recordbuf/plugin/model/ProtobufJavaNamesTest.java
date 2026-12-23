package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.JavaFeaturesProto;
import com.google.protobuf.JavaFeaturesProto.JavaFeatures;
import com.google.protobuf.JavaFeaturesProto.JavaFeatures.NestInFileClassFeature.NestInFileClass;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** The class names protoc 37.1 gives a file; each expectation was read from its output. */
class ProtobufJavaNamesTest {

  @Test
  void theFileNameInCamelCase() {
    assertEquals("FooBar", proto3("foo_bar"));
    assertEquals("ABC", proto3("dir/a.b-c"));
    assertEquals("Foo1Bar", proto3("foo1bar"));
    assertEquals("FOOBar", proto3("FOO_Bar"));
    assertEquals("1X", proto3("1x"));
  }

  @Test
  void aNameThatATypeOfTheFileHasGetsASuffix() {
    assertEquals("MOuterClass", proto3("m"));
    FileDescriptorProto.Builder nested = file("outer_x");
    nested.getMessageTypeBuilder(0).addNestedType(DescriptorProto.newBuilder().setName("OuterX"));
    assertEquals("OuterXOuterClass", name(nested));
    FileDescriptorProto.Builder nestedEnum = file("en");
    nestedEnum.getMessageTypeBuilder(0).addEnumType(EnumDescriptorProto.newBuilder().setName("En"));
    assertEquals("EnOuterClass", name(nestedEnum));
    assertEquals(
        "SvcOuterClass",
        name(file("svc").addService(ServiceDescriptorProto.newBuilder().setName("Svc"))));
  }

  @Test
  void optionsNameTheClassOrGiveEachMessageItsOwn() {
    FileDescriptorProto.Builder named = file("foo");
    named.getOptionsBuilder().setJavaOuterClassname("Custom");
    assertEquals("Custom", name(named));
    FileDescriptorProto.Builder multiple = file("foo");
    multiple.getOptionsBuilder().setJavaMultipleFiles(true);
    assertNull(name(multiple));
  }

  @Test
  void edition2023IsLikeProto3() {
    assertEquals("FooBar", name(edition(Edition.EDITION_2023)));
  }

  @Test
  void fromEdition2024AMessageHasItsOwnClassUnlessItAsksForTheFiles() {
    assertNull(name(edition(Edition.EDITION_2024)));

    FileDescriptorProto.Builder nested = edition(Edition.EDITION_2026);
    nested
        .getMessageTypeBuilder(0)
        .getOptionsBuilder()
        .getFeaturesBuilder()
        .setExtension(
            JavaFeaturesProto.java_,
            JavaFeatures.newBuilder().setNestInFileClass(NestInFileClass.YES).build());
    assertEquals("FooBarProto", name(nested));
  }

  private static String proto3(String stem) {
    return String.valueOf(name(file(stem)));
  }

  private static FileDescriptorProto.Builder edition(Edition edition) {
    return file("foo_bar").setSyntax("editions").setEdition(edition);
  }

  private static FileDescriptorProto.Builder file(String stem) {
    return FileDescriptorProto.newBuilder()
        .setName(stem + ".proto")
        .setSyntax("proto3")
        .addMessageType(DescriptorProto.newBuilder().setName("M"));
  }

  private static @Nullable String name(FileDescriptorProto.Builder file) {
    return new FileTable().protobufJavaHost(file.build(), "M");
  }
}
