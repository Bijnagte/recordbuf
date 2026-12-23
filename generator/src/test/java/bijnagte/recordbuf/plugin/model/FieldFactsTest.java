package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.FeatureSet;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** The facts protobuf-java's descriptors give for proto3 and for editions. */
class FieldFactsTest {

  private static final FeatureSet IMPLICIT =
      FeatureSet.newBuilder().setFieldPresence(FeatureSet.FieldPresence.IMPLICIT).build();
  private static final FeatureSet EXPLICIT =
      FeatureSet.newBuilder().setFieldPresence(FeatureSet.FieldPresence.EXPLICIT).build();
  private static final FeatureSet EXPANDED =
      FeatureSet.newBuilder()
          .setRepeatedFieldEncoding(FeatureSet.RepeatedFieldEncoding.EXPANDED)
          .build();

  @Test
  void aProto3ScalarTracksPresenceOnlyWhenOptional() {
    assertFalse(proto3(field("a", FieldDescriptorProto.Type.TYPE_INT32)).presence());

    DescriptorProto.Builder message =
        DescriptorProto.newBuilder()
            .addField(
                field("a", FieldDescriptorProto.Type.TYPE_INT32)
                    .setProto3Optional(true)
                    .setOneofIndex(0))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("_a"));
    assertTrue(facts(file("proto3"), message).presence());
    assertFalse(FieldFacts.isOneofMember(message.getField(0)));
  }

  @Test
  void aMemberOfADeclaredOneofLeavesPresenceToTheOneof() {
    DescriptorProto.Builder message =
        DescriptorProto.newBuilder()
            .addField(field("a", FieldDescriptorProto.Type.TYPE_INT32).setOneofIndex(0))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"));

    assertFalse(facts(file("proto3"), message).presence());
    assertTrue(FieldFacts.isOneofMember(message.getField(0)));
  }

  @Test
  void messagesTrackPresenceAndRepeatedFieldsDoNot() {
    FieldDescriptorProto.Builder message =
        field("a", FieldDescriptorProto.Type.TYPE_MESSAGE).setTypeName(".p.M");

    assertTrue(proto3(message).presence());
    assertFalse(proto3(message.setLabel(FieldDescriptorProto.Label.LABEL_REPEATED)).presence());
  }

  @Test
  void aRepeatedNumberIsPackedUnlessTheSchemaSaysOtherwise() {
    FieldDescriptorProto.Builder numbers =
        field("a", FieldDescriptorProto.Type.TYPE_INT32)
            .setLabel(FieldDescriptorProto.Label.LABEL_REPEATED);

    assertFalse(proto3(numbers).unpacked());
    numbers.getOptionsBuilder().setPacked(false);
    assertTrue(proto3(numbers).unpacked());
    // A string can never be packed, so there is nothing to say about it.
    assertFalse(
        proto3(
                field("a", FieldDescriptorProto.Type.TYPE_STRING)
                    .setLabel(FieldDescriptorProto.Label.LABEL_REPEATED))
            .unpacked());
  }

  @Test
  void anEditionTracksPresenceUnlessAFileOrFieldSaysOtherwise() {
    for (Edition edition : List.of(Edition.EDITION_2023, Edition.EDITION_2024)) {
      FileDescriptorProto.Builder file = file("editions").setEdition(edition);
      assertTrue(facts(file, message(field("a", FieldDescriptorProto.Type.TYPE_INT32))).presence());

      file.getOptionsBuilder().setFeatures(IMPLICIT);
      assertFalse(
          facts(file, message(field("a", FieldDescriptorProto.Type.TYPE_INT32))).presence());

      FieldDescriptorProto.Builder explicit = field("a", FieldDescriptorProto.Type.TYPE_INT32);
      explicit.getOptionsBuilder().setFeatures(EXPLICIT);
      assertTrue(facts(file, message(explicit)).presence());
    }
  }

  @Test
  void anEditionPacksUnlessToldToExpand() {
    FileDescriptorProto.Builder file = file("editions").setEdition(Edition.EDITION_2023);
    FieldDescriptorProto.Builder numbers =
        field("a", FieldDescriptorProto.Type.TYPE_INT32)
            .setLabel(FieldDescriptorProto.Label.LABEL_REPEATED);

    assertFalse(facts(file, message(numbers)).unpacked());
    numbers.getOptionsBuilder().setFeatures(EXPANDED);
    assertTrue(facts(file, message(numbers)).unpacked());
  }

  @Test
  void filesResolveWithTheSettingsOfTheirOwnSyntax() {
    FileDescriptorProto imported =
        file("editions")
            .setEdition(Edition.EDITION_2023)
            .setName("imported.proto")
            .addMessageType(
                message(field("a", FieldDescriptorProto.Type.TYPE_INT32)).setName("Imported"))
            .build();
    FileDescriptorProto importing =
        file("proto3")
            .addDependency("imported.proto")
            .addMessageType(message(field("a", FieldDescriptorProto.Type.TYPE_INT32)).setName("M"))
            .build();
    FileTable table = new FileTable();
    table.addAll(List.of(imported, importing));

    var linked = table.link(importing);

    assertFalse(FieldFacts.of(linked.getMessageTypes().get(0).getFields().get(0)).presence());
    var other = linked.getDependencies().get(0).getMessageTypes().get(0);
    assertTrue(FieldFacts.of(other.getFields().get(0)).presence());
  }

  @Test
  void aMissingImportIsNamed() {
    FileDescriptorProto file = file("proto3").addDependency("gone.proto").build();

    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> new FileTable().link(file));

    assertEquals(
        "p.proto: the imported file gone.proto is not in the request",
        Objects.requireNonNull(e.getMessage()));
  }

  private static FieldFacts proto3(FieldDescriptorProto.Builder field) {
    return facts(file("proto3"), message(field));
  }

  private static FieldFacts facts(
      FileDescriptorProto.Builder file, DescriptorProto.Builder message) {
    FileDescriptorProto complete =
        file.clone().addMessageType(message.clone().setName("M")).build();
    return FieldFacts.of(
        new FileTable().link(complete).getMessageTypes().get(0).getFields().get(0));
  }

  private static FileDescriptorProto.Builder file(String syntax) {
    return FileDescriptorProto.newBuilder().setName("p.proto").setPackage("p").setSyntax(syntax);
  }

  private static DescriptorProto.Builder message(FieldDescriptorProto.Builder field) {
    return DescriptorProto.newBuilder().addField(field);
  }

  private static FieldDescriptorProto.Builder field(String name, FieldDescriptorProto.Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(1)
        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
        .setType(type);
  }
}
