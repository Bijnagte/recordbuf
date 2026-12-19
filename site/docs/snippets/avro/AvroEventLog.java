package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.OrderEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.avro.util.ClassSecurityValidator;
import org.springframework.stereotype.Component;
import petstore.v1.OrderEventAvro;

/**
 * An {@link EventLog} that stores each event as Avro bytes, the way it would be written to a file
 * or a topic. The record is wrapped in its generated Avro wrapper and unwrapped again, so the
 * sample has no mapping code of its own.
 */
@Component
public class AvroEventLog implements EventLog {

// --8<-- [start:trust]
  static {
    // Avro refuses to instantiate classes it was not told to trust. The generated Avro wrappers
    // live in the proto's package, so trust that package alongside Avro's defaults.
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.getGlobal(),
            type -> type.getPackageName().equals("petstore.v1"))); // (1)
  }
// --8<-- [end:trust]

  private final CopyOnWriteArrayList<ByteBuffer> encoded = new CopyOnWriteArrayList<>();

// --8<-- [start:append]
  @Override
  public void append(OrderEvent event) {
    try {
      encoded.add(OrderEventAvro.of(event).toByteBuffer()); // (1)
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
// --8<-- [end:append]

  @Override
  public List<OrderEvent> events() {
    return encoded.stream().map(AvroEventLog::decode).toList();
  }

// --8<-- [start:decode]
  private static OrderEvent decode(ByteBuffer bytes) {
    try {
      return OrderEventAvro.fromByteBuffer(bytes.duplicate()).record(); // (2)
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
// --8<-- [end:decode]
}
