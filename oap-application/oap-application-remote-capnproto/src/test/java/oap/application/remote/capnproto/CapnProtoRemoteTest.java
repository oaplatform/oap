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

package oap.application.remote.capnproto;

import com.sun.net.httpserver.HttpServer;
import oap.application.ApplicationConfiguration;
import oap.application.ApplicationException;
import oap.application.Kernel;
import oap.application.module.Module;
import oap.application.remote.RemoteInvocationException;
import oap.application.remote.RemoteInvocationHandler;
import oap.application.remote.RemoteLocation;
import oap.testng.Fixtures;
import oap.testng.Ports;
import org.capnproto.MessageBuilder;
import org.capnproto.Serialize;
import org.capnproto.StructList;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

import static oap.application.remote.capnproto.TestProto.point;
import static oap.testng.Asserts.urlOfTestResource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CapnProtoRemoteTest extends Fixtures {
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

        TestProto.Point.Reader moved = client.move( point( 1, 2, "a" ), point( 10, 20, null ) );
        assertThat( moved.getX() ).isEqualTo( 11 );
        assertThat( moved.getY() ).isEqualTo( 22 );
        assertThat( moved.getLabel() ).isEqualTo( "a" );

        assertThat( client.toBuilder( TestProto.builder( 3, 0, null ) ).getX() ).isEqualTo( 30 );
        assertThat( client.same( null ) ).isNull();

        CompletableFuture<TestProto.Point.Reader> async = client.async( point( 5, 6, null ) );
        assertThat( async.get().getLabel() ).isEqualTo( "async" );

        assertThatThrownBy( () -> client.fail( point( 0, 0, "x" ) ) )
            .isInstanceOf( IllegalStateException.class )
            .hasMessage( "fail x" );
    }

    @Test
    public void stream() {
        PointService client = client();

        try( Stream<TestProto.Point.Reader> stream = client.line( point( 3, 0, null ) ) ) {
            assertThat( stream.map( TestProto.Point.Reader::getLabel ) ).containsExactly( "p0", "p1", "p2" );
        }
        try( Stream<TestProto.Point.Reader> stream = client.line( point( 0, 0, null ) ) ) {
            assertThat( stream ).isEmpty();
        }
        try( Stream<TestProto.Point.Reader> stream = client.brokenLine( point( 3, 0, null ) ) ) {
            assertThatThrownBy( () -> stream.map( TestProto.Point.Reader::getLabel ).toList() )
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessage( "broken at 1" );
        }
    }

    /**
     * A client built only from remote.capnp, as a client in another language would do.
     */
    @Test
    public void rawClient() throws Exception {
        HttpResponse<byte[]> response = post( request( 1, "capnproto-remoting.point-service", "move",
            point( 1, 1, "raw" ), point( 1, 2, null ) ) );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.headers().firstValue( "Content-Type" ) ).contains( CapnProtoRemoteCodec.CONTENT_TYPE );
        ReadableByteChannel channel = Channels.newChannel( new ByteArrayInputStream( response.body() ) );
        RemoteProto.Response.Reader value = Serialize.read( channel ).getRoot( RemoteProto.Response.factory );
        assertThat( value.getKind() ).isEqualTo( RemoteProto.Kind.VALUE );
        TestProto.Point.Reader point = value.getValue().getAs( TestProto.Point.factory );
        assertThat( point.getX() ).isEqualTo( 2 );
        assertThat( point.getY() ).isEqualTo( 3 );
        assertThat( point.getLabel() ).isEqualTo( "raw" );

        HttpResponse<byte[]> stream = post( request( 1, "capnproto-remoting.point-service", "line", point( 2, 0, null ) ) );
        assertThat( stream.statusCode() ).isEqualTo( 200 );
        ReadableByteChannel streamChannel = Channels.newChannel( new ByteArrayInputStream( stream.body() ) );
        RemoteProto.Response.Reader item0 = Serialize.read( streamChannel ).getRoot( RemoteProto.Response.factory );
        RemoteProto.Response.Reader item1 = Serialize.read( streamChannel ).getRoot( RemoteProto.Response.factory );
        RemoteProto.Response.Reader end = Serialize.read( streamChannel ).getRoot( RemoteProto.Response.factory );
        assertThat( item0.getKind() ).isEqualTo( RemoteProto.Kind.ITEM );
        assertThat( item0.getValue().getAs( TestProto.Point.factory ).getLabel() ).isEqualTo( "p0" );
        assertThat( item1.getKind() ).isEqualTo( RemoteProto.Kind.ITEM );
        assertThat( end.getKind() ).isEqualTo( RemoteProto.Kind.END );
    }

    @Test
    public void rawClientErrors() throws Exception {
        HttpResponse<byte[]> unknownMethod = post( request( 1, "capnproto-remoting.point-service", "unknown" ) );
        assertThat( unknownMethod.statusCode() ).isEqualTo( 404 );
        RemoteProto.Response.Reader error = Serialize.read( Channels.newChannel( new ByteArrayInputStream( unknownMethod.body() ) ) )
            .getRoot( RemoteProto.Response.factory );
        assertThat( error.getKind() ).isEqualTo( RemoteProto.Kind.ERROR );
        assertThat( error.getError().getType() ).isEqualTo( "oap.application.remote.RemoteInvocationException" );

        HttpResponse<byte[]> unknownService = post( request( 1, "capnproto-remoting.unknown", "move" ) );
        assertThat( unknownService.statusCode() ).isEqualTo( 404 );

        HttpResponse<byte[]> badVersion = post( request( 2, "capnproto-remoting.point-service", "move" ) );
        assertThat( badVersion.statusCode() ).isEqualTo( 400 );
        assertThat( new String( badVersion.body() ) ).contains( "unsupported protocol version 2" );
    }

    /**
     * A server without the capnproto codec (e.g. an old version) answers 200 with its own protocol.
     */
    @Test
    public void serverWithoutCodec() throws IOException {
        HttpServer server = HttpServer.create( new InetSocketAddress( "localhost", 0 ), 0 );
        server.createContext( "/remote/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add( "Content-Type", "application/octet-stream" );
            exchange.sendResponseHeaders( 200, 1 );
            exchange.getResponseBody().write( 0 );
            exchange.close();
        } );
        server.start();
        try {
            PointService client = ( PointService ) RemoteInvocationHandler.proxy( "test",
                new RemoteLocation( URI.create( "http://localhost:" + server.getAddress().getPort() + "/remote/" ),
                    "<modules.capnproto-remoting.point-service>", 5000, CapnProtoRemoteCodec.NAME ),
                PointService.class );

            assertThatThrownBy( () -> client.same( point( 1, 1, null ) ) )
                .isInstanceOf( RemoteInvocationException.class )
                .hasMessageContaining( "the server does not support remote codec 'capnproto'" )
                .hasMessageContaining( "application/octet-stream" );
        } finally {
            server.stop( 0 );
        }
    }

    @Test
    public void validation() {
        List<URL> modules = Module.CONFIGURATION.urlsFromClassPath();
        modules.add( urlOfTestResource( getClass(), "invalid.oap" ) );

        try( Kernel invalid = new Kernel( modules ) ) {
            assertThatCode( () -> invalid.start( Map.of( "boot.main", "capnproto-invalid-remoting" ) ) )
                .isInstanceOf( ApplicationException.class )
                .hasMessageContaining( "remote codec 'capnproto': overloaded method" )
                .hasMessageContaining( "parameter type java.lang.String is not supported" );
        }
    }

    private static byte[] request( int version, String service, String method, TestProto.Point.Reader... args ) throws IOException {
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Request.Builder request = message.initRoot( RemoteProto.Request.factory );
        request.setVersion( version );
        request.setService( service );
        request.setMethod( method );
        StructList.Builder<RemoteProto.Argument.Builder> arguments = request.initArguments( args.length );
        for( int i = 0; i < args.length; i++ ) {
            arguments.get( i ).getValue().setAs( TestProto.Point.factory, args[i] );
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Serialize.write( Channels.newChannel( out ), message );
        return out.toByteArray();
    }

    private HttpResponse<byte[]> post( byte[] body ) throws IOException, InterruptedException {
        try( HttpClient client = HttpClient.newHttpClient() ) {
            return client.send( HttpRequest.newBuilder( URI.create( "http://localhost:" + port + "/remote/" ) )
                .header( "Content-Type", CapnProtoRemoteCodec.CONTENT_TYPE )
                .POST( HttpRequest.BodyPublishers.ofByteArray( body ) )
                .build(), HttpResponse.BodyHandlers.ofByteArray() );
        }
    }
}
