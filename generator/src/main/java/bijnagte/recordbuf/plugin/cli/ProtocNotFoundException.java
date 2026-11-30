package bijnagte.recordbuf.plugin.cli;

/** No runnable protoc could be found. The message lists every place that was tried. */
final class ProtocNotFoundException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  ProtocNotFoundException(String message) {
    super(message);
  }
}
