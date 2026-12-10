package io.github.bijnagte.petstore.serde;

import io.micronaut.core.type.Argument;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import io.micronaut.serde.Serde;
import jakarta.inject.Singleton;
import java.io.IOException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Opt-in {@code -Pserde} build only: a Serde for Jackson 3's {@code JsonNode}, the value type of
 * the generated records' {@code jsonExtras}. It goes through plain Java values (maps, lists,
 * scalars) because Serde does not know Jackson trees.
 */
@Singleton
final class JsonNodeSerde implements Serde<JsonNode> {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Override
  public JsonNode deserialize(
      Decoder decoder, DecoderContext context, Argument<? super JsonNode> type) throws IOException {
    return MAPPER.valueToTree(decoder.decodeArbitrary());
  }

  @Override
  public void serialize(
      Encoder encoder, EncoderContext context, Argument<? extends JsonNode> type, JsonNode value)
      throws IOException {
    Argument<Object> any = Argument.OBJECT_ARGUMENT;
    context
        .findSerializer(any)
        .createSpecific(context, any)
        .serialize(encoder, context, any, MAPPER.treeToValue(value, Object.class));
  }
}
