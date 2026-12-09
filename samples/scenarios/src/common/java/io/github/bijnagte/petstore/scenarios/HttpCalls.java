package io.github.bijnagte.petstore.scenarios;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/** Plain HTTP calls against the target, on the JDK's {@link HttpClient}. */
public final class HttpCalls {

  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  private final URI base;

  /**
   * Creates the helper.
   *
   * @param target the app to call
   */
  public HttpCalls(PetStoreTarget target) {
    this(target.httpBase());
  }

  /**
   * Creates the helper from the HTTP base address alone, for code that is built before the target
   * (the fixtures).
   *
   * @param base the base URI of the HTTP server
   */
  public HttpCalls(URI base) {
    this.base = base;
  }

  /**
   * An HTTP response.
   *
   * @param status the status code
   * @param headers the response headers, looked up by name in any case
   * @param body the body text, empty when there is none
   */
  public record Reply(int status, Map<String, List<String>> headers, String body) {

    /**
     * Reads a response header.
     *
     * @param name the header name, in any case
     * @return the first value, or null when the response has none
     */
    public String header(String name) {
      List<String> values = headers.get(name);
      return values == null || values.isEmpty() ? null : values.get(0);
    }

    /**
     * Reads the body as a record.
     *
     * @param type the record type
     * @param <T> the record type
     * @return the value
     */
    public <T> T as(Class<T> type) {
      return ScenarioJson.read(body, type);
    }

    /**
     * Reads the body as a list of records.
     *
     * @param element the element type
     * @param <T> the element type
     * @return the list
     */
    public <T> List<T> asList(Class<T> element) {
      return ScenarioJson.readList(body, element);
    }

    /**
     * Parses the body as JSON.
     *
     * @return the tree
     */
    public JsonNode json() {
      return ScenarioJson.tree(body);
    }

    /**
     * Whether the status is 2xx.
     *
     * @return true for a success
     */
    public boolean isSuccess() {
      return status / 100 == 2;
    }
  }

  /**
   * Sends a GET.
   *
   * @param path the request path
   * @return the reply
   */
  public Reply get(String path) {
    return send(request(path).GET().build());
  }

  /**
   * Sends a POST with a JSON body.
   *
   * @param path the request path
   * @param json the body text
   * @return the reply
   */
  public Reply post(String path, String json) {
    return send(
        request(path)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json))
            .build());
  }

  /**
   * Sends a PUT with a JSON body.
   *
   * @param path the request path
   * @param json the body text
   * @return the reply
   */
  public Reply put(String path, String json) {
    return send(
        request(path)
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(json))
            .build());
  }

  /**
   * Sends a DELETE.
   *
   * @param path the request path
   * @return the reply
   */
  public Reply delete(String path) {
    return send(request(path).DELETE().build());
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(PetStoreTarget.resolve(base, path))
        .header("Accept", "application/json")
        .timeout(Duration.ofSeconds(30));
  }

  private static Reply send(HttpRequest request) {
    try {
      HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
      Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
      headers.putAll(response.headers().map());
      return new Reply(response.statusCode(), headers, response.body());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while calling " + request.uri(), e);
    }
  }
}
