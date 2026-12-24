package io.github.bijnagte.petstore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.util.JsonFormat;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.github.bijnagte.petstore.model.PetStatus;
import io.grpc.protobuf.ProtoFileDescriptorSupplier;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * The two JSON documents the docs site's views page compares: one pet, flat as its record writes it
 * and nested as protobuf tools see it. The nested one is printed by protobuf-java from the record's
 * wire bytes.
 */
class ViewsPageExamplesTest {

  private final Pet pet =
      Pet.builder()
          .id(UUID.fromString("3f2b8c1e-9a4d-4e7b-8c21-5d6f0a1b2c3d"))
          .name("Rex")
          .status(PetStatus.PET_STATUS_AVAILABLE)
          .tags(List.of("friendly"))
          .priceCents(12_000)
          .addedAt(Instant.parse("2026-12-01T10:15:30Z"))
          .build();

  @Test
  void theRecordWritesFlatJson() throws IOException {
    JsonMapper mapper = JsonMapper.builder().build();
    assertEquals(
        resource("pet-flat.json"), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(pet));
  }

  @Test
  void theWireKeepsEachViewAMessage() throws IOException {
    var schema =
        (ProtoFileDescriptorSupplier) PetServiceGrpc.getServiceDescriptor().getSchemaDescriptor();
    Descriptor descriptor = schema.getFileDescriptor().findMessageTypeByName("Pet");
    DynamicMessage message = DynamicMessage.parseFrom(descriptor, pet.toByteArray());
    assertEquals(resource("pet-nested.json"), JsonFormat.printer().print(message));
  }

  private static String resource(String name) throws IOException {
    try (InputStream in =
        Objects.requireNonNull(
            ViewsPageExamplesTest.class.getResourceAsStream("/docs/views/" + name), name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
    }
  }
}
