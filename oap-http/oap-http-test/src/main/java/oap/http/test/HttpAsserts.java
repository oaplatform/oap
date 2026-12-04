/*
 * The MIT License (MIT)
 *
 * Copyright (c) Open Application Platform Authors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package oap.http.test;

import com.google.common.net.MediaType;
import lombok.EqualsAndHashCode;
import lombok.SneakyThrows;
import lombok.ToString;
import lombok.experimental.ExtensionMethod;
import lombok.extern.slf4j.Slf4j;
import oap.http.Cookie;
import oap.http.Http;
import oap.http.Response;
import oap.http.client.JettyRequestExtensions;
import oap.http.client.OapHttpClient;
import oap.json.JsonException;
import oap.json.testng.JsonAsserts;
import oap.testng.Asserts;
import oap.util.BiStream;
import oap.util.Lists;
import oap.util.Maps;
import oap.util.Pair;
import oap.util.Stream;
import net.javacrumbs.jsonunit.assertj.JsonAssert;
import net.javacrumbs.jsonunit.assertj.JsonAssertions;
import org.apache.commons.io.IOUtils;
import org.assertj.core.api.AbstractIntegerAssert;
import org.assertj.core.api.Assertions;
import org.eclipse.jetty.client.BytesRequestContent;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.InputStreamRequestContent;
import org.eclipse.jetty.client.InputStreamResponseListener;
import org.eclipse.jetty.client.StringRequestContent;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.joda.time.DateTime;
import org.testng.internal.collections.Ints;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.HttpCookie;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

import static dev.khbd.interp4j.core.Interpolations.s;
import static java.net.HttpURLConnection.HTTP_OK;
import static oap.http.Http.ContentType.APPLICATION_JSON;
import static oap.http.Http.ContentType.APPLICATION_OCTET_STREAM;
import static oap.http.test.HttpAsserts.HttpAssertion.assertHttpResponse;
import static oap.http.test.HttpAsserts.JsonHttpAssertion.assertJsonResponse;
import static oap.io.content.ContentReader.ofString;
import static oap.testng.Asserts.assertString;
import static oap.testng.Asserts.contentOfTestResource;
import static oap.util.Pair.__;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fluent assertions for HTTP calls in tests.
 * <p>
 * The {@code assertGet}, {@code assertPost}, {@code assertPut}, {@code assertPatch} and {@code assertDelete} methods
 * send a request with a Jetty {@link HttpClient} ({@link #TEST_HTTP_CLIENT} unless a client is passed),
 * wait for the response, read the whole body into memory and return an {@link HttpAssertion} over it:
 * <pre>{@code
 * assertGet( httpUrl( port, "/api/items" ), __( "limit", 10 ) )
 *     .isOk()
 *     .containsHeader( "Cache-Control", "no-cache" )
 *     .respondedJson( "{\"items\": []}" );
 * }</pre>
 * Common rules of the request methods:
 * <ul>
 *     <li>query params and header values are converted with {@code toString()}, a {@code null} header value is sent as {@code ""};</li>
 *     <li>sending the request and waiting for the response time out after 10 minutes;</li>
 *     <li>redirects are not followed by {@link #TEST_HTTP_CLIENT};</li>
 *     <li>the status code is not checked - use {@link HttpAssertion#isOk()} or {@link HttpAssertion#hasCode(int)};</li>
 *     <li>the response {@code Content-Type} is kept without parameters
 *     ({@code text/plain; charset=UTF-8} becomes {@code text/plain}), without the header it is {@code application/octet-stream}.</li>
 * </ul>
 * Nested assertions: {@link HttpAssertion} - status, reason, headers, cookies and body of a response;
 * {@link JsonHttpAssertion} - a JSON response; {@link CookieHttpAssertion} - a single cookie.
 */
@ExtensionMethod( JettyRequestExtensions.class )
@Slf4j
@SuppressWarnings( "unused" )
public class HttpAsserts {
    /**
     * Shared Jetty client used by the request methods that do not take a client.
     * Built with the {@link OapHttpClient#customHttpClient()} defaults, so it does not follow redirects.
     */
    public static final HttpClient TEST_HTTP_CLIENT = OapHttpClient.customHttpClient().build();

    /**
     * Base URL of a local server.
     *
     * @param port local port
     * @return {@code http://localhost:<port>}
     */
    public static String httpPrefix( int port ) {
        return s( "http://localhost:${port}" );
    }

    /**
     * Builds a URL on localhost. The leading {@code /} of {@code suffix} is optional:
     * {@code httpUrl( 8080, "a" )} and {@code httpUrl( 8080, "/a" )} both return {@code http://localhost:8080/a}.
     *
     * @param port   local port
     * @param suffix path, optionally with a query string
     * @return {@code http://localhost:<port>/<suffix>}
     */
    public static String httpUrl( int port, String suffix ) {
        return httpPrefix( port ) + ( suffix.startsWith( "/" ) ? suffix : s( "/${suffix}" ) );
    }

    /**
     * Sends a GET request with query params via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri    request URI
     * @param params query params, name to value; values are converted with {@code toString()}
     * @return assertion over the response
     * @see #assertGet(HttpClient, String, Map, Map)
     */
    @SafeVarargs
    public static HttpAssertion assertGet( String uri, Pair<String, Object>... params ) throws UncheckedIOException {
        return assertGet( uri, Maps.of( params ), Map.of() );
    }

    /**
     * Sends a GET request with query params and headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri     request URI
     * @param params  query params, name to value; values are converted with {@code toString()}
     * @param headers request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     * @see #assertGet(HttpClient, String, Map, Map)
     */
    public static HttpAssertion assertGet( String uri, Map<String, Object> params, Map<String, Object> headers ) throws UncheckedIOException {
        return assertGet( TEST_HTTP_CLIENT, uri, params, headers );
    }

    /**
     * Sends a GET request with query params and headers via {@code client}.
     * The params are added to the query string of {@code uri}.
     *
     * @param client  Jetty client to send the request with
     * @param uri     request URI
     * @param params  query params, name to value; values are converted with {@code toString()}
     * @param headers request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertGet( org.eclipse.jetty.client.HttpClient client, String uri, Map<String, Object> params, Map<String, Object> headers ) throws UncheckedIOException {
        return getResponseAsHttpAssertion( client
            .newRequest( uri )
            .method( HttpMethod.GET )
            .addParams( params )
            .addHeaders( headers ) );
    }

    /**
     * Sends a POST request with a streamed body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, InputStream, String, Map)
     */
    public static HttpAssertion assertPost( String uri, InputStream content, @Nullable String contentType, Map<String, Object> headers ) {
        return assertPost( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a POST request with a streamed body via {@code httpClient}.
     * The body is sent without {@code Content-Length} (chunked), the stream is read until its end.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPost( org.eclipse.jetty.client.HttpClient httpClient, String uri, InputStream content, @Nullable String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.POST )
            .addHeaders( headers )
            .body( new InputStreamRequestContent( contentType, content, null ) ) );
    }

    /**
     * Sends a POST request with a streamed body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, InputStream, String, Map)
     */
    public static HttpAssertion assertPost( String uri, InputStream content, @Nullable String contentType ) {
        return assertPost( uri, content, contentType, Maps.of() );
    }

    /**
     * Sends a POST request with a binary body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, byte[], String, Map)
     */
    public static HttpAssertion assertPost( String uri, byte[] content, @Nullable String contentType, Map<String, Object> headers ) {
        return assertPost( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a POST request with a binary body via {@code httpClient}.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPost( org.eclipse.jetty.client.HttpClient httpClient, String uri, byte[] content, @Nullable String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.POST )
            .addHeaders( headers )
            .body( new BytesRequestContent( contentType, content ) ) );
    }

    /**
     * Sends a POST request with a text body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPost( String uri, String content, @Nullable String contentType, Map<String, Object> headers ) {
        return assertPost( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a POST request with a text body via {@code httpClient}.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPost( org.eclipse.jetty.client.HttpClient httpClient, String uri, String content, @Nullable String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.POST )
            .addHeaders( headers )
            .body( new StringRequestContent( contentType, content ) ) );
    }

    /**
     * Sends a POST request with a text body, the client default {@code Content-Type} and no extra headers
     * via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri     request URI
     * @param content request body, encoded as UTF-8
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPost( String uri, String content ) {
        return assertPost( uri, content, null, Maps.of() );
    }

    /**
     * Sends a POST request with a text body and the client default {@code Content-Type} via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri     request URI
     * @param content request body, encoded as UTF-8
     * @param headers request headers, name to value
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPost( String uri, String content, Map<String, Object> headers ) {
        return assertPost( uri, content, null, headers );
    }

    /**
     * Sends a POST request with a text body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPost(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPost( String uri, String content, String contentType ) {
        return assertPost( uri, content, contentType, Maps.of() );
    }

    /**
     * Sends the request and wraps the response into an {@link HttpAssertion}.
     * <ul>
     *     <li>sending the request and waiting for the response time out after 10 minutes;</li>
     *     <li>the body is read fully into memory, so the response can be checked several times;</li>
     *     <li>all header field lines are kept in the received order;</li>
     *     <li>{@code Content-Type} is kept without parameters, without the header it is {@code application/octet-stream}.</li>
     * </ul>
     * Errors of sending or waiting ({@code ExecutionException}, {@code TimeoutException}, ...) are rethrown as is,
     * undeclared ({@link SneakyThrows}).
     *
     * @param request prepared Jetty request
     * @return assertion over the response
     */
    @SneakyThrows
    private static HttpAssertion getResponseAsHttpAssertion( org.eclipse.jetty.client.Request request ) {
        InputStreamResponseListener listener = new InputStreamResponseListener();
        request
            .timeout( 10, TimeUnit.MINUTES )
            .send( listener );

        org.eclipse.jetty.client.Response response = listener.get( 10, TimeUnit.MINUTES );

        String contentType = response.getHeaders().get( Http.Headers.CONTENT_TYPE );
        String mediaType = contentType != null ? MediaType.parse( contentType ).withoutParameters().toString() : null;

        ArrayList<Pair<String, String>> headers = new ArrayList<>();
        HttpFields responseHeaders = response.getHeaders();
        responseHeaders.forEach( field -> {
            HttpHeader header = field.getHeader();
            headers.add( __( field.getName(), field.getValue() ) );
        } );

        try( InputStream input = listener.getInputStream() ) {
            byte[] bytes = IOUtils.toByteArray( input );

            return new HttpAssertion( new Response(
                request.getURI().toString(),
                response.getStatus(), response.getReason(), headers, mediaType != null ? mediaType
                : APPLICATION_OCTET_STREAM, new ByteArrayInputStream( bytes ) ) );
        }
    }

    /**
     * Sends a PUT request with a text body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPut(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPut( String uri, String content, String contentType ) {
        return assertPut( uri, content, contentType, Maps.of() );
    }

    /**
     * Sends a PUT request with a text body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPut(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPut( String uri, String content, String contentType, Map<String, Object> headers ) {
        return assertPut( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a PUT request with a text body via {@code httpClient}.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPut( org.eclipse.jetty.client.HttpClient httpClient, String uri, String content, String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.PUT )
            .addHeaders( headers )
            .body( new StringRequestContent( contentType, content ) )
        );
    }

    /**
     * Sends a PUT request with a binary body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPut(HttpClient, String, byte[], String, Map)
     */
    public static HttpAssertion assertPut( String uri, byte[] content, String contentType ) {
        return assertPut( uri, content, contentType, Maps.of() );
    }

    /**
     * Sends a PUT request with a binary body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPut(HttpClient, String, byte[], String, Map)
     */
    public static HttpAssertion assertPut( String uri, byte[] content, String contentType, Map<String, Object> headers ) {
        return assertPut( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a PUT request with a binary body via {@code httpClient}.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPut( org.eclipse.jetty.client.HttpClient httpClient, String uri, byte[] content, String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.PUT )
            .addHeaders( headers )
            .body( new BytesRequestContent( contentType, content ) )
        );
    }

    /**
     * Sends a PUT request with a streamed body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param is          request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPut(HttpClient, String, InputStream, String, Map)
     */
    public static HttpAssertion assertPut( String uri, InputStream is, String contentType ) {
        return assertPut( uri, is, contentType, Maps.of() );
    }

    /**
     * Sends a PUT request with a streamed body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param is          request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPut(HttpClient, String, InputStream, String, Map)
     */
    public static HttpAssertion assertPut( String uri, InputStream is, String contentType, Map<String, Object> headers ) {
        return assertPut( TEST_HTTP_CLIENT, uri, is, contentType, headers );
    }

    /**
     * Sends a PUT request with a streamed body via {@code httpClient}.
     * The body is sent without {@code Content-Length} (chunked), the stream is read until its end.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param is          request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPut( org.eclipse.jetty.client.HttpClient httpClient, String uri, InputStream is, String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.PUT )
            .addHeaders( headers )
            .body( new InputStreamRequestContent( contentType, is, null ) )
        );
    }

    /**
     * Sends a PATCH request with a binary body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPatch(HttpClient, String, byte[], String, Map)
     */
    public static HttpAssertion assertPatch( String uri, byte[] content, String contentType ) {
        return assertPatch( uri, content, contentType, Maps.of() );
    }

    /**
     * Sends a PATCH request with a binary body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPatch(HttpClient, String, byte[], String, Map)
     */
    public static HttpAssertion assertPatch( String uri, byte[] content, String contentType, Map<String, Object> headers ) {
        return assertPatch( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a PATCH request with a binary body via {@code httpClient}.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPatch( org.eclipse.jetty.client.HttpClient httpClient, String uri, byte[] content, String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.PATCH )
            .addHeaders( headers )
            .body( new BytesRequestContent( contentType, content ) )
        );
    }

    /**
     * Sends a PATCH request with a text body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPatch(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPatch( String uri, String content, String contentType ) {
        return assertPatch( uri, content, contentType, Maps.of() );
    }

    /**
     * Sends a PATCH request with a text body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPatch(HttpClient, String, String, String, Map)
     */
    public static HttpAssertion assertPatch( String uri, String content, String contentType, Map<String, Object> headers ) {
        return assertPatch( TEST_HTTP_CLIENT, uri, content, contentType, headers );
    }

    /**
     * Sends a PATCH request with a text body via {@code httpClient}.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param content     request body, encoded as UTF-8
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPatch( org.eclipse.jetty.client.HttpClient httpClient, String uri, String content, String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.PATCH )
            .addHeaders( headers )
            .body( new StringRequestContent( contentType, content ) )
        );
    }

    /**
     * Sends a PATCH request with a streamed body and no extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param is          request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @return assertion over the response
     * @see #assertPatch(HttpClient, String, InputStream, String, Map)
     */
    public static HttpAssertion assertPatch( String uri, InputStream is, String contentType ) {
        return assertPatch( uri, is, contentType, Maps.of() );
    }


    /**
     * Sends a PATCH request with a streamed body via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri         request URI
     * @param is          request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value
     * @return assertion over the response
     * @see #assertPatch(HttpClient, String, InputStream, String, Map)
     */
    public static HttpAssertion assertPatch( String uri, InputStream is, String contentType, Map<String, Object> headers ) {
        return assertPatch( TEST_HTTP_CLIENT, uri, is, contentType, headers );
    }

    /**
     * Sends a PATCH request with a streamed body via {@code httpClient}.
     * The body is sent without {@code Content-Length} (chunked), the stream is read until its end.
     *
     * @param httpClient  Jetty client to send the request with
     * @param uri         request URI
     * @param is          request body
     * @param contentType {@code Content-Type} of the body; {@code null} - the client default
     * @param headers     request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertPatch( org.eclipse.jetty.client.HttpClient httpClient, String uri, InputStream is, String contentType, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.PATCH )
            .addHeaders( headers )
            .body( new InputStreamRequestContent( contentType, is, null ) )
        );
    }

    /**
     * Sends a DELETE request via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri     request URI
     * @param headers request headers, name to value
     * @return assertion over the response
     * @see #assertDelete(HttpClient, String, Map)
     */
    public static HttpAssertion assertDelete( String uri, Map<String, Object> headers ) {
        return assertDelete( TEST_HTTP_CLIENT, uri, headers );
    }

    /**
     * Sends a DELETE request without a body via {@code httpClient}.
     *
     * @param httpClient Jetty client to send the request with
     * @param uri        request URI
     * @param headers    request headers, name to value; values are converted with {@code toString()}, {@code null} is sent as {@code ""}
     * @return assertion over the response
     */
    public static HttpAssertion assertDelete( org.eclipse.jetty.client.HttpClient httpClient, String uri, Map<String, Object> headers ) {
        return getResponseAsHttpAssertion( httpClient
            .newRequest( uri )
            .method( HttpMethod.DELETE )
            .addHeaders( headers )
        );
    }

    /**
     * Sends a DELETE request without extra headers via {@link #TEST_HTTP_CLIENT}.
     *
     * @param uri request URI
     * @return assertion over the response
     * @see #assertDelete(HttpClient, String, Map)
     */
    public static HttpAssertion assertDelete( String uri ) {
        return assertDelete( uri, Map.of() );
    }

    /**
     * Assertions over an HTTP {@link Response}: status code, reason phrase, headers, cookies and body.
     * <p>
     * Every check returns {@code this}, so checks can be chained; a failed check throws {@link AssertionError}.
     * Created by the request methods of {@link HttpAsserts} or by {@link #assertHttpResponse(Response)}.
     */
    @EqualsAndHashCode
    @ToString
    public static final class HttpAssertion {
        private final Response response;

        /**
         * Use the static factory method.
         *
         * @param response response to check
         */
        private HttpAssertion( Response response ) {
            this.response = response;
        }

        /**
         * Starts assertions over an existing response, e.g. one received with another client.
         * The response is checked as is: {@link #hasContentType(String)} compares {@link Response#contentType}
         * without dropping its parameters.
         *
         * @param response response to check
         * @return assertion over the response
         */
        public static HttpAssertion assertHttpResponse( Response response ) {
            return new HttpAssertion( response );
        }

        /**
         * Asserts that the status code is {@code 200 OK}.
         * The failure message contains the code, the reason phrase and the body.
         *
         * @return this assertion for chaining
         */
        public HttpAssertion isOk() {
            hasCode( HTTP_OK );
            return this;
        }

        /**
         * Asserts the status code.
         * The failure message contains the code, the reason phrase and the body.
         *
         * @param code expected status code
         * @return this assertion for chaining
         */
        public HttpAssertion hasCode( int code ) {
            assertThat( response.code )
                .as( "check http code (code = %s, reason = %s, body = %s)", response.code, response.reasonPhrase, response.contentString() )
                .isIn( code );
            return this;
        }

        /**
         * Asserts that the status code is one of {@code code}.
         * The failure message contains the code, the reason phrase and the body.
         *
         * @param code allowed status codes
         * @return this assertion for chaining
         */
        public HttpAssertion codeIsIn( int... code ) {
            assertThat( response.code )
                .as( "check http code (code = %s, reason = %s, body = %s)", response.code, response.reasonPhrase, response.contentString() )
                .isIn( Ints.asList( code ) );
            return this;
        }

        /**
         * Asserts that the reason phrase is equal to {@code reasonPhrase}, case-sensitively.
         *
         * @param reasonPhrase expected reason phrase, e.g. {@code OK}
         * @return this assertion for chaining
         */
        public HttpAssertion hasReason( String reasonPhrase ) {
            assertString( response.reasonPhrase ).isEqualTo( reasonPhrase );
            return this;
        }

        /**
         * Asserts that the reason phrase contains the substring {@code values}.
         *
         * @param values expected substring
         * @return this assertion for chaining
         */
        public HttpAssertion reasonContains( String values ) {
            assertString( response.reasonPhrase ).contains( values );
            return this;
        }

        /**
         * Asserts that a part of the reason phrase matches {@code pattern} ({@link java.util.regex.Matcher#find()},
         * not a match of the whole phrase).
         *
         * @param pattern regular expression
         * @return this assertion for chaining
         */
        public HttpAssertion reasonContainsPattern( Pattern pattern ) {
            assertString( response.reasonPhrase ).containsPattern( pattern );
            return this;
        }

        /**
         * Asserts that a part of the reason phrase matches the regular expression {@code pattern}
         * ({@link java.util.regex.Matcher#find()}, not a match of the whole phrase).
         *
         * @param pattern regular expression
         * @return this assertion for chaining
         */
        public HttpAssertion reasonContainsPattern( String pattern ) {
            assertString( response.reasonPhrase ).containsPattern( pattern );
            return this;
        }

        /**
         * Asserts the {@code Content-Type} of the response, compared exactly.
         * <p>
         * For responses received by the request methods of {@link HttpAsserts} the parameters are dropped:
         * compare with {@code application/json}, not with {@code application/json; charset=UTF-8}.
         *
         * @param contentType expected media type
         * @return this assertion for chaining
         */
        public HttpAssertion hasContentType( String contentType ) {
            assertString( response.contentType ).isEqualTo( contentType );
            return this;
        }

        /**
         * Asserts that the body, decoded as UTF-8, is equal to {@code body}.
         *
         * @param body expected body
         * @return this assertion for chaining
         */
        public HttpAssertion hasBody( String body ) {
            assertString( response.contentString() ).isEqualTo( body );
            return this;
        }

        /**
         * Asserts that the body, decoded as UTF-8, contains the substring {@code values}.
         *
         * @param values expected substring
         * @return this assertion for chaining
         */
        public HttpAssertion bodyContains( String values ) {
            assertString( response.contentString() ).contains( values );
            return this;
        }

        /**
         * Asserts that the body, decoded as UTF-8, does not contain the substring {@code values}.
         *
         * @param values unexpected substring
         * @return this assertion for chaining
         */
        public HttpAssertion bodyDoesNotContain( String values ) {
            assertString( response.contentString() ).doesNotContain( values );
            return this;
        }

        /**
         * Asserts that a part of the body, decoded as UTF-8, matches {@code pattern}
         * ({@link java.util.regex.Matcher#find()}, not a match of the whole body).
         *
         * @param pattern regular expression
         * @return this assertion for chaining
         */
        public HttpAssertion bodyContainsPattern( Pattern pattern ) {
            assertString( response.contentString() ).containsPattern( pattern );
            return this;
        }

        /**
         * Asserts that a part of the body, decoded as UTF-8, matches the regular expression {@code pattern}
         * ({@link java.util.regex.Matcher#find()}, not a match of the whole body).
         *
         * @param pattern regular expression
         * @return this assertion for chaining
         */
        public HttpAssertion bodyContainsPattern( String pattern ) {
            assertString( response.contentString() ).containsPattern( pattern );
            return this;
        }

        /**
         * Asserts the number of header field lines in the response.
         * <p>
         * Every field line is counted separately: two {@code Set-Cookie} lines count as 2,
         * and so do {@code Cache-Control} and {@code cache-control}.
         *
         * @param size expected number of header field lines
         * @return this assertion for chaining
         */
        public HttpAssertion hasHeadersSize( int size ) {
            assertThat( response.headers ).hasSize( size );

            return this;
        }

        /**
         * Asserts that the response has a header {@code name} with the value {@code value}.
         * <ul>
         *     <li>RFC 9110 §5.1: the field name is case-insensitive
         *     ({@code Content-Encoding}, {@code content-encoding} and {@code CONTENT-ENCODING} are the same header);</li>
         *     <li>the field value is compared as is, case-sensitively;</li>
         *     <li>RFC 9110 §5.3: several field lines with the same name are equivalent to one line
         *     with the values joined by {@code ", "}. The assertion passes if {@code value} is equal
         *     to one of the field lines or to the combined value.</li>
         * </ul>
         * Example: for {@code Cache-Control: no-cache} and {@code cache-control: no-store}
         * both {@code "no-cache"} and {@code "no-cache, no-store"} match, {@code "private"} does not.
         *
         * @param name  header name, case-insensitive
         * @param value expected value of one field line or of all the field lines joined by {@code ", "}
         * @return this assertion for chaining
         * @throws AssertionError if there is no such header or no value matches
         */
        public HttpAssertion containsHeader( String name, String value ) {
            List<String> values = headerValues( name );
            assertThat( values )
                .as( "header '%s' (headers = %s)", name, response.headers )
                .isNotEmpty();
            if( !values.contains( value ) )
                assertThat( String.join( ", ", values ) )
                    .as( "header '%s' (headers = %s)", name, response.headers )
                    .isEqualTo( value );
            return this;
        }

        /**
         * Asserts that the response has at least one header field line named {@code name}.
         * <p>
         * RFC 9110 §5.1: the field name is case-insensitive.
         *
         * @param name header name, case-insensitive
         * @return this assertion for chaining
         * @throws AssertionError if there is no such header
         */
        public HttpAssertion containsHeader( String name ) {
            assertThat( headerValues( name ) )
                .as( "header '%s' (headers = %s)", name, response.headers )
                .isNotEmpty();
            return this;
        }

        /**
         * Asserts that the response has no header field line named {@code name}.
         * <p>
         * RFC 9110 §5.1: the field name is case-insensitive, so the assertion fails
         * for any spelling of the name ({@code Date}, {@code date}, {@code DATE}).
         *
         * @param name header name, case-insensitive
         * @return this assertion for chaining
         * @throws AssertionError if the header is present
         */
        public HttpAssertion doesNotContainHeader( String name ) {
            assertThat( headerValues( name ) )
                .as( "header '%s' (headers = %s)", name, response.headers )
                .isEmpty();
            return this;
        }

        /**
         * Values of all the header field lines named {@code name}, compared case-insensitively
         * (RFC 9110 §5.1), in the order they appear in the response.
         *
         * @param name header name, case-insensitive
         * @return field values, empty if there is no such header
         */
        private List<String> headerValues( String name ) {
            return BiStream.of( response.headers )
                .filter( ( n, v ) -> name.equalsIgnoreCase( n ) )
                .mapToObj( ( n, v ) -> v )
                .toList();
        }

        /**
         * Asserts that the response sets a cookie named {@code name} and checks it with {@code assertion}.
         * <p>
         * Cookies are taken from all {@code Set-Cookie} header field lines (the header name is case-insensitive);
         * the cookie name is compared case-sensitively (RFC 6265 §4.1.1, §5.3: the name is an opaque token).
         * If several cookies have this name, the first one is checked.
         *
         * If there is no such cookie, the failure message lists the names of the cookies the response sets;
         * if {@code assertion} fails, its own failure is thrown as is.
         *
         * @param name      cookie name
         * @param assertion check of the cookie, e.g. {@code c -> assertThat( c.getValue() ).isEqualTo( "1" )}
         * @return this assertion for chaining
         */
        public HttpAssertion containsCookie( String name, Consumer<Cookie> assertion ) {
            List<Cookie> cookies = getCookies();
            Optional<Cookie> cookie = Stream.of( cookies ).filter( c -> c.getName().equals( name ) ).findAny();
            List<String> names = Lists.map( cookies, Cookie::getName );
            Assertions.assertThat( cookie )
                .withFailMessage( s( "no such cookie: ${name} (cookies = ${names})" ) )
                .isPresent();
            assertion.accept( cookie.get() );
            return this;
        }

        /**
         * Asserts that one of the {@code Set-Cookie} header field lines, parsed, is equal to {@code cookie}.
         * All the attributes are compared: name, value, path, domain, max-age, expires, discard, secure,
         * httpOnly, version and comment.
         *
         * @param cookie expected cookie
         * @return this assertion for chaining
         */
        public HttpAssertion containsCookie( Cookie cookie ) {
            Assertions.assertThat( getCookies() ).contains( cookie );
            return this;
        }

        /**
         * Asserts that one of the {@code Set-Cookie} header field lines, parsed, is equal to {@code cookie}, parsed.
         *
         * @param cookie {@code Set-Cookie} header value, e.g. {@code sid=1; Path=/; HttpOnly}
         * @return this assertion for chaining
         * @see #containsCookie(Cookie)
         */
        public HttpAssertion containsCookie( String cookie ) {
            return containsCookie( Cookie.parseSetCookieHeader( cookie ) );
        }

        /**
         * Checks the cookies set by the response with {@code cons}.
         * <p>
         * Cookies are taken from all {@code Set-Cookie} header field lines (the header name is case-insensitive),
         * in the order they appear in the response:
         * <pre>{@code
         * assertGet( url )
         *     .cookies( c -> c.cookie( "sid" ).hasValue( "1" ).isHttpOnly() );
         * }</pre>
         *
         * @param cons check of the cookies
         * @return this assertion for chaining
         */
        public HttpAssertion cookies( Consumer<CookiesHttpAssertion> cons ) {
            cons.accept( new CookiesHttpAssertion( getCookies() ) );
            return this;
        }

        /**
         * Cookies of all the {@code Set-Cookie} header field lines (the header name is case-insensitive),
         * in the order they appear in the response.
         *
         * @return parsed cookies, empty if the response sets no cookies
         */
        private List<Cookie> getCookies() {
            return BiStream.of( response.headers )
                .filter( ( name, value ) -> "Set-Cookie".equalsIgnoreCase( name ) )
                .mapToObj( ( name, value ) -> Cookie.parseSetCookieHeader( value ) )
                .toList();
        }

        /**
         * Runs a custom check over the response. Same as {@link #satisfies(Consumer)}.
         *
         * @param condition check that throws {@link AssertionError} on failure
         * @return this assertion for chaining
         */
        public HttpAssertion is( Consumer<Response> condition ) {
            condition.accept( response );
            return this;
        }

        /**
         * Asserts the status code, the reason phrase, {@code Content-Type} and the body at once.
         *
         * @param code         expected status code
         * @param reasonPhrase expected reason phrase
         * @param contentType  expected media type, see {@link #hasContentType(String)}
         * @param body         expected body, decoded as UTF-8
         * @return this assertion for chaining
         */
        public HttpAssertion responded( int code, String reasonPhrase, String contentType, String body ) {
            return this.hasCode( code )
                .hasReason( reasonPhrase )
                .hasContentType( contentType )
                .hasBody( body );
        }

        /**
         * Asserts the status code, the reason phrase, the JSON body and {@code Content-Type: application/json}.
         * JSON is compared ignoring the order of object keys, the order of array elements matters.
         *
         * @param code         expected status code
         * @param reasonPhrase expected reason phrase
         * @param body         expected JSON
         * @return this assertion for chaining
         */
        public HttpAssertion respondedJson( int code, String reasonPhrase, String body ) {
            return respondedJson( code, reasonPhrase, body, Map.of() );
        }

        /**
         * Asserts the status code, the reason phrase, the JSON body and {@code Content-Type: application/json}.
         * JSON is compared ignoring the order of object keys, the order of array elements matters.
         * <p>
         * Before the comparison the {@code substitutions} are written into the actual JSON, e.g. to replace
         * generated ids or timestamps with the values of the expected JSON; the expected JSON is not changed.
         *
         * @param code          expected status code
         * @param reasonPhrase  expected reason phrase
         * @param body          expected JSON
         * @param substitutions dot-separated path in the actual JSON to the value to put there
         * @return this assertion for chaining
         */
        public HttpAssertion respondedJson( int code, String reasonPhrase, String body, Map<String, Object> substitutions ) {
            assertJsonResponse( response )
                .isEqualTo( code, reasonPhrase, body, substitutions )
                .hasJsonContentType();
            return this;
        }

        /**
         * Asserts {@code 200 OK}, the JSON body and {@code Content-Type: application/json}.
         *
         * @param json expected JSON
         * @return this assertion for chaining
         * @see #respondedJson(int, String, String)
         */
        public HttpAssertion respondedJson( String json ) {
            return respondedJson( json, Map.of() );
        }

        /**
         * Asserts {@code 200 OK}, the JSON body and {@code Content-Type: application/json}.
         *
         * @param json          expected JSON
         * @param substitutions dot-separated path in the actual JSON to the value to put there before the comparison
         * @return this assertion for chaining
         * @see #respondedJson(int, String, String, Map)
         */
        public HttpAssertion respondedJson( String json, Map<String, Object> substitutions ) {
            return respondedJson( HTTP_OK, "OK", json, substitutions );
        }

        /**
         * Asserts {@code 200 OK}, {@code Content-Type: application/json} and that the body is equal to the JSON
         * of the test resource {@code <ContextClassSimpleName>/<resource>}, which is looked up relative to {@code contextClass}.
         *
         * @param contextClass test class the resource belongs to
         * @param resource     resource name, e.g. {@code expected.json}
         * @return this assertion for chaining
         * @throws AssertionError if the resource is not found
         * @see Asserts#contentOfTestResource(Class, String, oap.io.content.ContentReader)
         */
        public HttpAssertion respondedJson( Class<?> contextClass, String resource ) {
            return respondedJson( contentOfTestResource( contextClass, resource, ofString() ) );
        }

        /**
         * Asserts {@code 200 OK}, {@code Content-Type: application/json} and that the body is equal to the JSON
         * of the test resource {@code <ContextClassSimpleName>/<resource>}, which is looked up relative to {@code contextClass}.
         *
         * @param contextClass  test class the resource belongs to
         * @param resource      resource name, e.g. {@code expected.json}
         * @param substitutions dot-separated path in the actual JSON to the value to put there before the comparison
         * @return this assertion for chaining
         * @throws AssertionError if the resource is not found
         * @see #respondedJson(int, String, String, Map)
         */
        public HttpAssertion respondedJson( Class<?> contextClass, String resource, Map<String, Object> substitutions ) {
            return respondedJson( contentOfTestResource( contextClass, resource, ofString() ), substitutions );
        }

        /**
         * Runs a custom check over the response.
         *
         * @param assertion check that throws {@link AssertionError} on failure
         * @return this assertion for chaining
         */
        public HttpAssertion satisfies( Consumer<Response> assertion ) {
            assertion.accept( response );
            return this;
        }

        /**
         * Parses the JSON body into an object of {@code clazz}.
         *
         * @param clazz target class
         * @param <T>   target type
         * @return parsed body
         * @throws AssertionError if the response has no body or the body cannot be parsed
         */
        public <T> T unmarshal( Class<T> clazz ) {
            try {
                Optional<T> unmarshal = response.unmarshal( clazz );
                assertThat( unmarshal ).isPresent();
                return unmarshal.get();
            } catch( JsonException e ) {
                throw Assertions.<AssertionError>fail( e.getMessage(), e );
            }
        }

        /**
         * Starts string assertions over the body decoded as UTF-8.
         *
         * @return string assertion over the body decoded as UTF-8; the actual value is {@code null} if the response has no body
         */
        public Asserts.StringAssertion body() {
            return assertString( response.contentString() );
        }

        /**
         * Starts string assertions over the body converted by {@code conv}, e.g. a compressed or non-UTF-8 body.
         *
         * @param conv converts the raw body to a string, e.g. decompresses and decodes it;
         *             gets {@code null} if the response has no body
         * @return string assertion over the converted body
         */
        public Asserts.StringAssertion body( Function<byte[], String> conv ) {
            return assertString( conv.apply( response.content() ) );
        }

        /**
         * Starts <a href="https://github.com/lukas-krecan/JsonUnit">JsonUnit</a> assertions over the body
         * decoded as UTF-8, see {@link JsonAssertions#assertThatJson(Object)}.
         * <p>
         * Nothing is checked by this method itself; neither the status code nor {@code Content-Type} is checked,
         * use {@link #isOk()}, {@link #hasCode(int)} and {@link #hasContentType(String)} before it:
         * <pre>{@code
         * assertGet( url )
         *     .isOk()
         *     .hasContentType( APPLICATION_JSON )
         *     .bodyJson()
         *     .whenIgnoringPaths( "createdAt" )
         *     .isEqualTo( "{\"id\": \"${json-unit.any-number}\", \"items\": []}" );
         * }</pre>
         * By default the order of object keys is ignored, the order of array elements matters
         * ({@code when( Option.IGNORING_ARRAY_ORDER )} changes that).
         *
         * @return JsonUnit assertion over the body
         */
        public JsonAssert.ConfigurableJsonAssert bodyJson() {
            return JsonAssertions.assertThatJson( response.contentString() );
        }
    }

    /**
     * Assertions over a list of cookies, see {@link HttpAssertion#cookies(Consumer)}.
     */
    public static final class CookiesHttpAssertion {
        private final List<Cookie> cookies;

        /**
         * Use {@link HttpAssertion#cookies(Consumer)}.
         *
         * @param cookies cookies to check
         */
        private CookiesHttpAssertion( Collection<Cookie> cookies ) {
            this.cookies = List.copyOf( cookies );
        }

        /**
         * Converts {@link HttpCookie}s into {@link Cookie}s: a negative max-age becomes no max-age ({@code null}),
         * {@code expires} is not set.
         *
         * @param cookies cookies to check
         */
        @SneakyThrows
        public CookiesHttpAssertion( List<HttpCookie> cookies ) {
            this.cookies = Lists.map( cookies, c -> Cookie.builder( c.getName(), c.getValue() )
                .withPath( c.getPath() )
                .withDomain( c.getDomain() )
                .withMaxAge( c.getMaxAge() < 0 ? null : ( int ) c.getMaxAge() )
//                .withExpires( c.getMaxAge() <= 0 ? null : new Date( ( whenCreatedFieldGet( c ) + c.getMaxAge() ) * 1000L ) )
                .withDiscard( c.getDiscard() )
                .withSecure( c.getSecure() )
                .withHttpOnly( c.isHttpOnly() )
                .withVersion( c.getVersion() )
                .withComment( c.getComment() )
                .build() );
        }

        /**
         * Asserts that there is a cookie named {@code name} and returns assertions over it.
         * The name is compared case-sensitively (RFC 6265 §4.1.1, §5.3: the name is an opaque token).
         * If several cookies have this name, the first one is returned.
         *
         * @param name cookie name
         * @return assertion over the cookie
         */
        public CookieHttpAssertion cookie( String name ) {
            Optional<Cookie> cookie = Stream.of( cookies ).filter( c -> c.getName().equals( name ) ).findAny();

            assertThat( cookie ).isPresent();
            return CookieHttpAssertion.assertCookie( cookie.get() );
        }
    }

    /**
     * Assertions over a single {@link Cookie}. Every check returns {@code this}, so checks can be chained.
     */
    public static final class CookieHttpAssertion {
        private final Cookie cookie;

        /**
         * Use {@link #assertCookie(Cookie)}.
         *
         * @param cookie cookie to check
         */
        private CookieHttpAssertion( Cookie cookie ) {
            this.cookie = cookie;
        }

        /**
         * Starts assertions over a cookie.
         *
         * @param cookie cookie to check
         * @return assertion over the cookie
         */
        public static CookieHttpAssertion assertCookie( Cookie cookie ) {
            return new CookieHttpAssertion( cookie );
        }

        /**
         * Asserts that the cookie value is equal to {@code value}, case-sensitively.
         *
         * @param value expected value
         * @return this assertion for chaining
         */
        public CookieHttpAssertion hasValue( String value ) {
            assertString( cookie.getValue() ).isEqualTo( value );
            return this;
        }

        /**
         * Asserts that the cookie value is equal to {@code String.valueOf( value )}.
         *
         * @param value expected value
         * @return this assertion for chaining
         */
        public CookieHttpAssertion hasValue( Object value ) {
            return hasValue( String.valueOf( value ) );
        }

        /**
         * Asserts the {@code Domain} attribute, compared exactly as it was received.
         *
         * @param domain expected domain
         * @return this assertion for chaining
         */
        public CookieHttpAssertion hasDomain( String domain ) {
            assertString( cookie.getDomain() ).isEqualTo( domain );
            return this;
        }

        /**
         * Asserts that the {@code Expires} attribute is equal to {@code expiration}, to the millisecond.
         * {@code Expires} in {@code Set-Cookie} has a precision of one second.
         *
         * @param expiration expected expiration time
         * @return this assertion for chaining
         */
        public CookieHttpAssertion expiresAt( DateTime expiration ) {
            assertThat( cookie.getExpires() ).isEqualTo( expiration.toDate() );
            return this;
        }

        /**
         * Asserts that the {@code Expires} attribute is equal to or after {@code expiration}.
         *
         * @param expiration earliest allowed expiration time
         * @return this assertion for chaining
         */
        public CookieHttpAssertion expiresAfter( DateTime expiration ) {
            assertThat( cookie.getExpires() ).isAfterOrEqualTo( expiration.toDate() );
            return this;
        }

        /**
         * Asserts the {@code Path} attribute, compared exactly.
         *
         * @param path expected path
         * @return this assertion for chaining
         */
        public CookieHttpAssertion hasPath( String path ) {
            assertString( cookie.getPath() ).isEqualTo( path );
            return this;
        }

        /**
         * Starts integer assertions over the {@code Max-Age} attribute.
         *
         * @return integer assertion over the {@code Max-Age} attribute. If it is not set, the actual value is
         * {@code -1} for a cookie parsed from {@code Set-Cookie} and {@code null} for a cookie built
         * with {@link Cookie#builder(String, String)} or converted from {@link HttpCookie}
         */
        public AbstractIntegerAssert<?> maxAge() {
            return assertThat( cookie.getMaxAge() );
        }

        /**
         * Asserts that the cookie has no {@code Max-Age} attribute (a session cookie, RFC 6265 §5.3).
         * <p>
         * Both markers of a missing {@code Max-Age} are accepted: {@code null}
         * ({@link Cookie#builder(String, String)}, {@link CookiesHttpAssertion#CookiesHttpAssertion(List)})
         * and {@code -1} (parsing of {@code Set-Cookie}). The parser does not tell an explicit {@code Max-Age=-1}
         * from a missing attribute, so {@code Max-Age=-1} passes too.
         *
         * @return this assertion for chaining
         * @see #hasMaxAge(int)
         */
        public CookieHttpAssertion hasNotMaxAge() {
            assertThat( cookie.getMaxAge() )
                .as( "cookie '%s' Max-Age", cookie.getName() )
                .isIn( null, -1 );
            return this;
        }

        /**
         * Asserts the {@code Max-Age} attribute.
         *
         * @param maxAge expected max-age in seconds
         * @return this assertion for chaining
         */
        public CookieHttpAssertion hasMaxAge( int maxAge ) {
            assertThat( cookie.getMaxAge() ).isEqualTo( maxAge );
            return this;
        }

        /**
         * Asserts that the cookie has the {@code Secure} attribute.
         *
         * @return this assertion for chaining
         */
        public CookieHttpAssertion isSecure() {
            assertThat( cookie.isSecure() ).isTrue();
            return this;
        }

        /**
         * Asserts that the cookie does not have the {@code Secure} attribute.
         *
         * @return this assertion for chaining
         */
        public CookieHttpAssertion isNotSecure() {
            assertThat( cookie.isSecure() ).isFalse();
            return this;
        }

        /**
         * Asserts that the cookie has the {@code HttpOnly} attribute.
         *
         * @return this assertion for chaining
         */
        public CookieHttpAssertion isHttpOnly() {
            assertThat( cookie.isHttpOnly() ).isTrue();
            return this;
        }

        /**
         * Asserts that the cookie does not have the {@code HttpOnly} attribute.
         *
         * @return this assertion for chaining
         */
        public CookieHttpAssertion isNotHttpOnly() {
            assertThat( cookie.isHttpOnly() ).isFalse();
            return this;
        }

    }

    /**
     * Assertions over a JSON response. JSON is compared ignoring the order of object keys,
     * the order of array elements matters. Every check returns {@code this}, so checks can be chained.
     */
    public static final class JsonHttpAssertion {
        private final Response response;

        /**
         * Use the static factory method.
         *
         * @param response response to check
         */
        private JsonHttpAssertion( Response response ) {
            this.response = response;
        }

        /**
         * Starts JSON assertions over a response. Nothing is checked by this method itself.
         *
         * @param response response to check
         * @return assertion over the response
         */
        public static JsonHttpAssertion assertJsonResponse( Response response ) {
            return new JsonHttpAssertion( response );
        }

        /**
         * Asserts the status code, the reason phrase and the JSON body. {@code Content-Type} is not checked,
         * see {@link #hasJsonContentType()}.
         *
         * @param code         expected status code
         * @param reasonPhrase expected reason phrase
         * @param body         expected JSON
         * @return this assertion for chaining
         */
        public JsonHttpAssertion isEqualTo( int code, String reasonPhrase, String body ) {
            return isEqualTo( code, reasonPhrase, body, Map.of() );
        }

        /**
         * Asserts the status code, the reason phrase and the JSON body. {@code Content-Type} is not checked,
         * see {@link #hasJsonContentType()}.
         * <p>
         * Before the comparison the {@code substitutions} are written into the actual JSON, e.g. to replace
         * generated ids or timestamps with the values of the expected JSON; the expected JSON is not changed.
         *
         * @param code          expected status code
         * @param reasonPhrase  expected reason phrase
         * @param body          expected JSON
         * @param substitutions dot-separated path in the actual JSON to the value to put there
         * @return this assertion for chaining
         */
        public JsonHttpAssertion isEqualTo( int code, String reasonPhrase, String body, Map<String, Object> substitutions ) {
            assertHttpResponse( response )
                .hasCode( code )
                .hasReason( reasonPhrase );
            assertJson().isEqualTo( body, substitutions );
            return this;
        }

        /**
         * Asserts {@code 200 OK} and the JSON body. {@code Content-Type} is not checked.
         *
         * @param json expected JSON
         * @return this assertion for chaining
         */
        public JsonHttpAssertion isEqualTo( String json ) {
            return this.isEqualTo( HTTP_OK, "OK", json );
        }

        /**
         * Asserts {@code 200 OK} and that the body is equal to the JSON of the test resource
         * {@code <ContextClassSimpleName>/<resource>}, which is looked up relative to {@code contextClass}.
         * {@code Content-Type} is not checked.
         *
         * @param contextClass test class the resource belongs to
         * @param resource     resource name, e.g. {@code expected.json}
         * @return this assertion for chaining
         * @throws AssertionError if the resource is not found
         */
        public JsonHttpAssertion isEqualTo( Class<?> contextClass, String resource ) {
            return this.isEqualTo( contentOfTestResource( contextClass, resource, ofString() ) );
        }

        /**
         * Starts JSON assertions over the body, without checking the status code or {@code Content-Type}.
         *
         * @return JSON assertion over the body
         */
        public JsonAsserts.JsonAssertion assertJson() {
            return JsonAsserts.assertJson( response.contentString() );
        }

        /**
         * Asserts {@code Content-Type: application/json}, see {@link HttpAssertion#hasContentType(String)}.
         *
         * @return this assertion for chaining
         */
        public JsonHttpAssertion hasJsonContentType() {
            assertHttpResponse( response ).hasContentType( APPLICATION_JSON );
            return this;
        }
    }
}
