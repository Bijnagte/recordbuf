public record Greeting(
    String text,
    @Nullable Instant sentAt,
    List<String> tags,
    @Nullable Audience audience,
    @Nullable Map<String, JsonNode> jsonExtras,
    UnknownFields unknownFields) {

  public sealed interface Audience {
    record UserValue(String value) implements Audience {}

    record GroupValue(String value) implements Audience {}
  }

  // builder(), toBuilder(), toByteArray(), fromBytes(byte[]), ...
}
