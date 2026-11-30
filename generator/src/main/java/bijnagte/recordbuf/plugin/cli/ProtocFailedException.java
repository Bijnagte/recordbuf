package bijnagte.recordbuf.plugin.cli;

/** protoc rejected the input. The message is protoc's own diagnostics. */
final class ProtocFailedException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  ProtocFailedException(String message) {
    super(message);
  }
}
