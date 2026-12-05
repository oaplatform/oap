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

package oap.application.remote.flatbuffers;

import com.google.flatbuffers.FlatBufferBuilder;
import oap.application.ApplicationConfiguration;
import oap.application.ApplicationException;
import oap.application.Kernel;
import oap.application.module.Module;
import oap.testng.Fixtures;
import oap.testng.Ports;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

import static oap.application.remote.flatbuffers.Point.point;
import static oap.testng.Asserts.urlOfTestResource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FlatBuffersRemoteTest extends Fixtures {
    private Kernel kernel;
    private int port;

    @BeforeMethod
    public void start() {
        port = Ports.getFreePort( getClass() );

        List<URL> modules = Module.CONFIGURATION.urlsFromClassPath();
        modules.add( urlOfTestResource( getClass(), "module.oap" ) );
        kernel = new Kernel( modules );
        kernel.start( ApplicationConfiguration.load( urlOfTestResource( getClass(), "application.conf" ),
            List.of(), Map.of( "HTTP_PORT", port ) ) );
    }

    @AfterMethod
    public void stop() {
        kernel.close();
    }

    private PointService client() {
        return kernel.<PointService>service( "*.point-client" ).orElseThrow();
    }

    @Test
    public void invoke() throws ExecutionException, InterruptedException {
        PointService client = client();

        Point moved = client.move( point( 1, 2, "a" ), point( 10, 20, null ) );
        assertThat( moved.x() ).isEqualTo( 11 );
        assertThat( moved.y() ).isEqualTo( 22 );
        assertThat( moved.label() ).isEqualTo( "a" );

        assertThat( client.same( null ) ).isNull();
        assertThat( client.async( point( 5, 6, null ) ).get().label() ).isEqualTo( "async" );

        assertThatThrownBy( () -> client.fail( point( 0, 0, "x" ) ) )
            .isInstanceOf( IllegalStateException.class )
            .hasMessage( "fail x" );
    }

    @Test
    public void stream() {
        PointService client = client();

        try( Stream<Point> stream = client.line( point( 3, 0, null ) ) ) {
            assertThat( stream.map( Point::label ) ).containsExactly( "p0", "p1", "p2" );
        }
        try( Stream<Point> stream = client.line( point( 0, 0, null ) ) ) {
            assertThat( stream ).isEmpty();
        }
        try( Stream<Point> stream = client.brokenLine( point( 3, 0, null ) ) ) {
            assertThatThrownBy( () -> stream.map( Point::label ).toList() )
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessage( "broken at 1" );
        }
    }

    /**
     * A client built only from remote.fbs, as a client in another language would do.
     */
    @Test
    public void rawClient() throws Exception {
        HttpResponse<byte[]> response = post( request( 1, "flatbuffers-remoting.point-service", "move",
            point( 1, 1, "raw" ), point( 1, 2, null ) ) );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.headers().firstValue( "Content-Type" ) ).contains( FlatBuffersRemoteCodec.CONTENT_TYPE );
        DataInputStream body = new DataInputStream( new ByteArrayInputStream( response.body() ) );
        RemoteFbs.Response value = RemoteFbs.Response.getRoot( FlatBuffersRemoteCodec.readMessage( body ) );
        assertThat( value.kind() ).isEqualTo( RemoteFbs.Kind.VALUE );
        Point point = Point.getRootAsPoint( value.value() );
        assertThat( point.x() ).isEqualTo( 2 );
        assertThat( point.y() ).isEqualTo( 3 );
        assertThat( point.label() ).isEqualTo( "raw" );
        assertThat( body.available() ).isZero();

        HttpResponse<byte[]> stream = post( request( 1, "flatbuffers-remoting.point-service", "line", point( 2, 0, null ) ) );
        assertThat( stream.statusCode() ).isEqualTo( 200 );
        DataInputStream streamBody = new DataInputStream( new ByteArrayInputStream( stream.body() ) );
        RemoteFbs.Response item0 = RemoteFbs.Response.getRoot( FlatBuffersRemoteCodec.readMessage( streamBody ) );
        RemoteFbs.Response item1 = RemoteFbs.Response.getRoot( FlatBuffersRemoteCodec.readMessage( streamBody ) );
        RemoteFbs.Response end = RemoteFbs.Response.getRoot( FlatBuffersRemoteCodec.readMessage( streamBody ) );
        assertThat( item0.kind() ).isEqualTo( RemoteFbs.Kind.ITEM );
        assertThat( Point.getRootAsPoint( item0.value() ).label() ).isEqualTo( "p0" );
        assertThat( item1.kind() ).isEqualTo( RemoteFbs.Kind.ITEM );
        assertThat( end.kind() ).isEqualTo( RemoteFbs.Kind.END );
        assertThat( streamBody.available() ).isZero();
    }

    @Test
    public void rawClientErrors() throws Exception {
        HttpResponse<byte[]> unknownMethod = post( request( 1, "flatbuffers-remoting.point-service", "unknown" ) );
        assertThat( unknownMethod.statusCode() ).isEqualTo( 404 );
        RemoteFbs.Response error = RemoteFbs.Response.getRoot( FlatBuffersRemoteCodec.readMessage(
            new DataInputStream( new ByteArrayInputStream( unknownMethod.body() ) ) ) );
        assertThat( error.kind() ).isEqualTo( RemoteFbs.Kind.ERROR );
        assertThat( error.error().type() ).isEqualTo( "oap.application.remote.RemoteInvocationException" );

        HttpResponse<byte[]> unknownService = post( request( 1, "flatbuffers-remoting.unknown", "move" ) );
        assertThat( unknownService.statusCode() ).isEqualTo( 404 );

        HttpResponse<byte[]> badVersion = post( request( 2, "flatbuffers-remoting.point-service", "move" ) );
        assertThat( badVersion.statusCode() ).isEqualTo( 400 );
        assertThat( new String( badVersion.body() ) ).contains( "unsupported protocol version 2" );

        HttpResponse<byte[]> garbage = post( new byte[] { 1, 2, 3 } );
        assertThat( garbage.statusCode() ).isEqualTo( 400 );
    }

    @Test
    public void validation() {
        List<URL> modules = Module.CONFIGURATION.urlsFromClassPath();
        modules.add( urlOfTestResource( getClass(), "invalid.oap" ) );

        try( Kernel invalid = new Kernel( modules ) ) {
            assertThatCode( () -> invalid.start( Map.of( "boot.main", "flatbuffers-invalid-remoting" ) ) )
                .isInstanceOf( ApplicationException.class )
                .hasMessageContaining( "remote codec 'flatbuffers': overloaded method" )
                .hasMessageContaining( "parameter type java.lang.String is not supported" );
        }
    }

    private static byte[] request( int version, String service, String method, Point... args ) {
        FlatBufferBuilder builder = new FlatBufferBuilder( 256 );
        int[] arguments = new int[args.length];
        for( int i = 0; i < args.length; i++ ) {
            ByteBuffer source = args[i].getByteBuffer();
            int value = builder.createByteVector( source.duplicate() );
            arguments[i] = RemoteFbs.Argument.create( builder, 0, value );
        }
        int argumentsVector = RemoteFbs.Request.createArgumentsVector( builder, arguments );
        int serviceOffset = builder.createString( service );
        int methodOffset = builder.createString( method );
        builder.finishSizePrefixed( RemoteFbs.Request.create( builder, version, serviceOffset, methodOffset, argumentsVector ) );
        return builder.sizedByteArray();
    }

    private HttpResponse<byte[]> post( byte[] body ) throws IOException, InterruptedException {
        try( HttpClient client = HttpClient.newHttpClient() ) {
            return client.send( HttpRequest.newBuilder( URI.create( "http://localhost:" + port + "/remote/" ) )
                .header( "Content-Type", FlatBuffersRemoteCodec.CONTENT_TYPE )
                .POST( HttpRequest.BodyPublishers.ofByteArray( body ) )
                .build(), HttpResponse.BodyHandlers.ofByteArray() );
        }
    }
}
