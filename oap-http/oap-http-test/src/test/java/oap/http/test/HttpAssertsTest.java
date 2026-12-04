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

import oap.http.Cookie;
import oap.http.Response;
import oap.http.test.HttpAsserts.CookieHttpAssertion;
import oap.http.test.HttpAsserts.CookiesHttpAssertion;
import net.javacrumbs.jsonunit.core.Option;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.net.HttpCookie;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.nio.charset.StandardCharsets.UTF_8;
import static oap.http.test.HttpAsserts.HttpAssertion.assertHttpResponse;
import static oap.util.Pair.__;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class HttpAssertsTest {
    private static Response response() {
        return new Response( "http://localhost/", 200, "OK", List.of(
            __( "content-encoding", "gzip" ),
            __( "Cache-Control", "no-cache" ),
            __( "cache-control", "no-store" )
        ) );
    }

    @Test
    public void containsHeaderIgnoresNameCase() {
        assertHttpResponse( response() )
            .containsHeader( "Content-Encoding" )
            .containsHeader( "CONTENT-ENCODING" )
            .containsHeader( "content-encoding" )
            .containsHeader( "Content-Encoding", "gzip" )
            .containsHeader( "CONTENT-ENCODING", "gzip" );
    }

    @Test
    public void containsHeaderValueIsCaseSensitive() {
        assertThatThrownBy( () -> assertHttpResponse( response() ).containsHeader( "Content-Encoding", "GZIP" ) )
            .isInstanceOf( AssertionError.class );
    }

    @Test
    public void containsHeaderMultipleFieldLines() {
        assertHttpResponse( response() )
            .containsHeader( "Cache-Control", "no-cache" )
            .containsHeader( "CACHE-CONTROL", "no-store" )
            .containsHeader( "cache-control", "no-cache, no-store" );

        assertThatThrownBy( () -> assertHttpResponse( response() ).containsHeader( "Cache-Control", "private" ) )
            .isInstanceOf( AssertionError.class );
    }

    @Test
    public void containsHeaderMissing() {
        assertThatThrownBy( () -> assertHttpResponse( response() ).containsHeader( "Date" ) )
            .isInstanceOf( AssertionError.class );
        assertThatThrownBy( () -> assertHttpResponse( response() ).containsHeader( "Date", "x" ) )
            .isInstanceOf( AssertionError.class );
    }

    @Test
    public void cookies() {
        Response response = new Response( "http://localhost/", 200, "OK", List.of(
            __( "Set-Cookie", "sid=1; Path=/; HttpOnly" ),
            __( "set-cookie", "lang=en; Domain=example.com; Secure" )
        ) );

        assertHttpResponse( response ).cookies( c -> {
            c.cookie( "sid" ).hasValue( "1" ).hasPath( "/" ).isHttpOnly().isNotSecure();
            c.cookie( "lang" ).hasValue( "en" ).hasDomain( "example.com" ).isSecure().isNotHttpOnly();
        } );

        assertThatThrownBy( () -> assertHttpResponse( response ).cookies( c -> c.cookie( "unknown" ) ) )
            .isInstanceOf( AssertionError.class );
        assertThatThrownBy( () -> assertHttpResponse( response ).cookies( c -> c.cookie( "sid" ).hasValue( "2" ) ) )
            .isInstanceOf( AssertionError.class );
    }

    @Test
    public void containsCookieMessage() {
        Response response = new Response( "http://localhost/", 200, "OK", List.of(
            __( "Set-Cookie", "sid=1; Path=/" ),
            __( "Set-Cookie", "lang=en" )
        ) );

        assertHttpResponse( response ).containsCookie( "sid", c -> assertThat( c.getValue() ).isEqualTo( "1" ) );

        assertThatThrownBy( () -> assertHttpResponse( response ).containsCookie( "unknown", c -> {} ) )
            .isInstanceOf( AssertionError.class )
            .hasMessage( "no such cookie: unknown (cookies = [sid, lang])" );

        assertThatThrownBy( () -> assertHttpResponse( response ).containsCookie( "sid", c -> assertThat( c.getValue() ).as( "sid value" ).isEqualTo( "2" ) ) )
            .isInstanceOf( AssertionError.class )
            .hasMessageContaining( "sid value" )
            .hasMessageNotContaining( "no such cookie" );
    }

    @Test
    public void cookieNameIsCaseSensitive() {
        Response response = new Response( "http://localhost/", 200, "OK", List.of(
            __( "Set-Cookie", "SID=upper" ),
            __( "set-cookie", "sid=lower" )
        ) );

        assertHttpResponse( response )
            .containsCookie( "SID", c -> assertThat( c.getValue() ).isEqualTo( "upper" ) )
            .containsCookie( "sid", c -> assertThat( c.getValue() ).isEqualTo( "lower" ) )
            .cookies( c -> {
                c.cookie( "SID" ).hasValue( "upper" );
                c.cookie( "sid" ).hasValue( "lower" );
            } );

        assertThatThrownBy( () -> assertHttpResponse( response ).containsCookie( "Sid", c -> {} ) )
            .isInstanceOf( AssertionError.class )
            .hasMessage( "no such cookie: Sid (cookies = [SID, sid])" );
        assertThatThrownBy( () -> assertHttpResponse( response ).cookies( c -> c.cookie( "Sid" ) ) )
            .isInstanceOf( AssertionError.class );
    }

    @Test
    public void bodyJson() {
        Response response = new Response( "http://localhost/", 200, "OK", List.of(), "application/json",
            new ByteArrayInputStream( "{\"b\": [1, 2], \"a\": \"x\", \"id\": 42, \"createdAt\": 1733300000}".getBytes( UTF_8 ) ) );

        assertHttpResponse( response )
            .isOk()
            .hasContentType( "application/json" )
            .bodyJson()
            .whenIgnoringPaths( "createdAt" )
            .isEqualTo( "{\"a\": \"x\", \"b\": [1, 2], \"id\": \"${json-unit.any-number}\"}" );

        assertHttpResponse( response ).bodyJson().node( "b" ).isArray().containsExactly( 1, 2 );
        assertHttpResponse( response ).bodyJson().when( Option.IGNORING_ARRAY_ORDER ).node( "b" ).isEqualTo( "[2, 1]" );

        assertThatThrownBy( () -> assertHttpResponse( response ).bodyJson().node( "b" ).isEqualTo( "[2, 1]" ) )
            .isInstanceOf( AssertionError.class );
        assertThatThrownBy( () -> assertHttpResponse( response ).bodyJson().node( "a" ).isEqualTo( "y" ) )
            .isInstanceOf( AssertionError.class );
    }

    @Test
    public void hasNotMaxAge() {
        Response response = new Response( "http://localhost/", 200, "OK", List.of(
            __( "Set-Cookie", "session=1; Path=/" ),
            __( "Set-Cookie", "persistent=1; Max-Age=3600" )
        ) );

        assertHttpResponse( response ).cookies( c -> {
            c.cookie( "session" ).hasNotMaxAge();
            c.cookie( "persistent" ).hasMaxAge( 3600 );
        } );
        assertThatThrownBy( () -> assertHttpResponse( response ).cookies( c -> c.cookie( "persistent" ).hasNotMaxAge() ) )
            .isInstanceOf( AssertionError.class );

        CookieHttpAssertion.assertCookie( Cookie.builder( "built", "1" ).build() ).hasNotMaxAge();
        assertThatThrownBy( () -> CookieHttpAssertion.assertCookie( Cookie.builder( "built", "1" ).withMaxAge( 0 ).build() ).hasNotMaxAge() )
            .isInstanceOf( AssertionError.class );

        new CookiesHttpAssertion( List.of( new HttpCookie( "http", "1" ) ) ).cookie( "http" ).hasNotMaxAge();
    }

    @Test
    public void cookiesConsumerIsCalled() {
        AtomicBoolean called = new AtomicBoolean();

        assertHttpResponse( response() ).cookies( c -> called.set( true ) );

        assertThat( called ).isTrue();
    }

    @Test
    public void doesNotContainHeaderIgnoresNameCase() {
        assertHttpResponse( response() ).doesNotContainHeader( "Date" );

        assertThatThrownBy( () -> assertHttpResponse( response() ).doesNotContainHeader( "Content-Encoding" ) )
            .isInstanceOf( AssertionError.class );
        assertThatThrownBy( () -> assertHttpResponse( response() ).doesNotContainHeader( "CACHE-CONTROL" ) )
            .isInstanceOf( AssertionError.class );
    }
}
