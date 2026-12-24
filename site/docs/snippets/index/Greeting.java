public record Greeting(
    String text,
    @Nullable Instant sentAt,
    List<String> tags,
    @Nullable Audience audience,
    @Nullable Map<String, JsonNode> jsonExtras, // (1)
    UnknownFields unknownFields) { // (2)

  public sealed interface Audience { // (3)
    record UserValue(String value) implements Audience {}

    record GroupValue(String value) implements Audience {}
  }

  // builder(), toBuilder(), toByteArray(), fromBytes(byte[]), ...
}
