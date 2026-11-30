package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.load;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.messageNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.DescriptorProtos.UninterpretedOption;
import com.google.protobuf.UnknownFieldSet;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * U1 of the GraphQL input types plan: the {@code recordbuf.graphql_usage} option (tag 50019) is
 * read into {@link Message#graphqlUsage()}, and {@link ProtoFile#serviceRequestTypes()} lists the
 * proto FQNs of the rpc request types in the file's services.
 */
@SuppressWarnings("BadImport")
class GraphQlUsageOptionTest {

  private static final int GRAPHQL_USAGE_TAG = 50019;

  private static DescriptorProto.Builder withUsageNumber(DescriptorProto.Builder m, long number) {
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(
                GRAPHQL_USAGE_TAG, UnknownFieldSet.Field.newBuilder().addVarint(number).build())
            .build();
    return m.setOptions(MessageOptions.newBuilder().setUnknownFields(option));
  }

  private static DescriptorProto.Builder withUsageIdentifier(
      DescriptorProto.Builder m, String identifier) {
    UninterpretedOption option =
        UninterpretedOption.newBuilder()
            .addName(
                UninterpretedOption.NamePart.newBuilder()
                    .setNamePart("recordbuf.graphql_usage")
                    .setIsExtension(true))
            .setIdentifierValue(identifier)
            .build();
    return m.setOptions(MessageOptions.newBuilder().addUninterpretedOption(option));
  }

  private static GraphQlUsage usageOf(DescriptorProto.Builder m) {
    return messageNamed(load(file("shop.proto", null, m)), "Pet").graphqlUsage();
  }

  private static MethodDescriptorProto method(String name, String inputType, boolean streaming) {
    return MethodDescriptorProto.newBuilder()
        .setName(name)
        .setInputType(inputType)
        .setOutputType(".shop.Reply")
        .setClientStreaming(streaming)
        .build();
  }

  private static FileDescriptorProto withServices(ServiceDescriptorProto... services) {
    FileDescriptorProto.Builder file =
        file("shop.proto", null, message("Reply", stringField("id", 1))).toBuilder();
    for (ServiceDescriptorProto s : services) file.addService(s);
    return file.build();
  }

  private static ServiceDescriptorProto service(String name, MethodDescriptorProto... methods) {
    ServiceDescriptorProto.Builder s = ServiceDescriptorProto.newBuilder().setName(name);
    for (MethodDescriptorProto m : methods) s.addMethod(m);
    return s.build();
  }

  @Test
  void eachDeclaredValueLoadsFromTheVarintPath() {
    assertEquals(
        GraphQlUsage.DEFAULT, usageOf(withUsageNumber(message("Pet", stringField("id", 1)), 0)));
    assertEquals(
        GraphQlUsage.OUTPUT, usageOf(withUsageNumber(message("Pet", stringField("id", 1)), 1)));
    assertEquals(
        GraphQlUsage.INPUT, usageOf(withUsageNumber(message("Pet", stringField("id", 1)), 2)));
    assertEquals(
        GraphQlUsage.BOTH, usageOf(withUsageNumber(message("Pet", stringField("id", 1)), 3)));
  }

  @Test
  void absentOptionLoadsDefault() {
    assertEquals(GraphQlUsage.DEFAULT, usageOf(message("Pet", stringField("id", 1))));
  }

  @Test
  void identifierValueLoadsFromTheUninterpretedPath() {
    DescriptorProto.Builder pet =
        withUsageIdentifier(message("Pet", stringField("id", 1)), "RECORDBUF_GRAPHQL_INPUT");

    assertEquals(GraphQlUsage.INPUT, usageOf(pet));
  }

  @Test
  void unknownEnumNumberFailsNamingTheMessageAndOption() {
    DescriptorProto.Builder pet = withUsageNumber(message("Pet", stringField("id", 1)), 9);

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> load(file("shop.proto", null, pet)));

    String m = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(m.contains("Pet") && m.contains("recordbuf.graphql_usage") && m.contains("9"), m);
  }

  @Test
  void unknownIdentifierFailsNamingTheMessageAndOption() {
    DescriptorProto.Builder pet =
        withUsageIdentifier(message("Pet", stringField("id", 1)), "RECORDBUF_GRAPHQL_SIDEWAYS");

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> load(file("shop.proto", null, pet)));

    String m = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(m.contains("Pet") && m.contains("recordbuf.graphql_usage"), m);
  }

  @Test
  void requestTypesOfEveryRpcAreRecordedInOrderWithoutDuplicates() {
    FileDescriptorProto file =
        withServices(
            service(
                "Shop",
                method("Add", ".shop.AddReq", false),
                method("Upload", ".other.Req", true),
                method("AddAgain", ".shop.AddReq", false)),
            service("Admin", method("Purge", ".shop.PurgeReq", false)));

    assertEquals(
        List.of("shop.AddReq", "other.Req", "shop.PurgeReq"), load(file).serviceRequestTypes());
  }

  @Test
  void wellKnownRequestTypeRecordsNothing() {
    FileDescriptorProto file =
        withServices(service("Shop", method("Ping", ".google.protobuf.Empty", false)));

    assertEquals(List.of(), load(file).serviceRequestTypes());
  }

  @Test
  void fileWithoutServicesHasNoRequestTypes() {
    assertEquals(List.of(), load(file("shop.proto", null)).serviceRequestTypes());
  }
}
