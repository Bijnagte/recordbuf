package io.github.bijnagte.petstore.serde;

import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.PetStatus;
import io.micronaut.core.type.Argument;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;
import io.micronaut.serde.Serde;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.function.IntFunction;

/**
 * Opt-in {@code -Pserde} build only: the proto3 JSON enum rule the recordbuf Jackson module
 * applies, which Serde's built-in enum support lacks. An enum is written by name and read from its
 * name or its number. One class per enum, because a Serde bean is registered per type.
 */
final class ProtoEnumSerdes {

  private ProtoEnumSerdes() {}

  abstract static class ProtoEnumSerde<E extends Enum<E>> implements Serde<E> {
    private final Class<E> type;
    private final IntFunction<E> byNumber;

    ProtoEnumSerde(Class<E> type, IntFunction<E> byNumber) {
      this.type = type;
      this.byNumber = byNumber;
    }

    @Override
    public E deserialize(Decoder decoder, DecoderContext context, Argument<? super E> argument)
        throws IOException {
      Object raw = decoder.decodeArbitrary();
      try {
        if (raw instanceof Number number) {
          return byNumber.apply(number.intValue());
        }
        return Enum.valueOf(type, String.valueOf(raw));
      } catch (IllegalArgumentException e) {
        throw decoder.createDeserializationException(
            "Not a " + type.getSimpleName() + ": " + raw, raw);
      }
    }

    @Override
    public void serialize(
        Encoder encoder, EncoderContext context, Argument<? extends E> argument, E value)
        throws IOException {
      encoder.encodeString(value.name());
    }
  }

  @Singleton
  static final class PetStatusSerde extends ProtoEnumSerde<PetStatus> {
    PetStatusSerde() {
      super(PetStatus.class, PetStatus::forNumber);
    }
  }

  @Singleton
  static final class OrderStatusSerde extends ProtoEnumSerde<OrderStatus> {
    OrderStatusSerde() {
      super(OrderStatus.class, OrderStatus::forNumber);
    }
  }
}
