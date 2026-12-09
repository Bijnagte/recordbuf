package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Posts GraphQL documents to {@code /graphql} and parses the response. */
public final class GraphQlClient {

  private final HttpCalls http;

  /**
   * Creates the client.
   *
   * @param target the app to call
   */
  public GraphQlClient(PetStoreTarget target) {
    this(target.httpBase());
  }

  /**
   * Creates the client from the HTTP base address alone, for code that is built before the target
   * (the fixtures).
   *
   * @param base the base URI of the HTTP server
   */
  public GraphQlClient(URI base) {
    this.http = new HttpCalls(base);
  }

  /**
   * A parsed GraphQL response.
   *
   * @param body the whole response, {@code {"data": ..., "errors": ...}}
   */
  public record Response(JsonNode body) {

    /**
     * The {@code data} member.
     *
     * @return the data, a missing node when there is none
     */
    public JsonNode data() {
      return body.path("data");
    }

    /**
     * The {@code errors} member.
     *
     * @return the errors array, a missing node when there are none
     */
    public JsonNode errors() {
      return body.path("errors");
    }

    /**
     * Fails when the response carries errors.
     *
     * @return this response
     */
    public Response assertNoErrors() {
      assertTrue(errors().isMissingNode() || errors().isEmpty(), body.toString());
      return this;
    }

    /**
     * The classification the server put on the {@code index}th error: {@code
     * extensions.classification}.
     *
     * @param index the error's position
     * @return the classification, such as {@code NOT_FOUND} or {@code BAD_REQUEST}
     */
    public String classification(int index) {
      return errors().path(index).path("extensions").path("classification").asString();
    }

    /**
     * The message of the {@code index}th error.
     *
     * @param index the error's position
     * @return the message
     */
    public String message(int index) {
      return errors().path(index).path("message").asString();
    }
  }

  /**
   * Executes a document with variables.
   *
   * @param query the document
   * @param variables the variables
   * @return the response
   */
  public Response execute(String query, Map<String, Object> variables) {
    Map<String, Object> request = new LinkedHashMap<>();
    request.put("query", query);
    request.put("variables", variables);
    HttpCalls.Reply reply = http.post("/graphql", ScenarioJson.write(request));
    assertTrue(reply.status() == 200, reply.status() + " " + reply.body());
    return new Response(reply.json());
  }

  /**
   * Executes a document without variables.
   *
   * @param query the document
   * @return the response
   */
  public Response execute(String query) {
    return execute(query, Map.of());
  }
}
