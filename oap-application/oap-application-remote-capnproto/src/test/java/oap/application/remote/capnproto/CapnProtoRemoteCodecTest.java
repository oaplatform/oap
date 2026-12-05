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

import oap.application.remote.RemoteCodecs;
import oap.application.remote.RemoteInvocationException;
import oap.application.remote.RemoteRequest;
import oap.util.Result;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.Stream;

import static oap.application.remote.capnproto.TestProto.point;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CapnProtoRemoteCodecTest {
    private final CapnProtoRemoteCodec codec = new CapnProtoRemoteCodec();
    private final PointServiceImpl service = new PointServiceImpl();

    private Result<Object, Throwable> call( String name, Object... args ) throws Exception {
        Method method = List.of( PointService.class.getMethods() ).stream().filter( m -> m.getName().equals( name ) ).findAny().orElseThrow();

        ByteArrayOutputStream request = new ByteArrayOutputStream();
        codec.writeRequest( request, "module.service", method, args );

        RemoteRequest remoteRequest = codec.readRequest( new ByteArrayInputStream( request.toByteArray() ) );
        assertThat( remoteRequest.service() ).isEqualTo( "module.service" );
        assertThat( remoteRequest.method() ).isEqualTo( name );
        Method serverMethod = remoteRequest.resolve( service.getClass() );

        ByteArrayOutputStream response = new ByteArrayOutputStream();
        try {
            Object value = serverMethod.invoke( service, remoteRequest.arguments( serverMethod ) );
            if( value instanceof java.util.concurrent.CompletableFuture<?> cf ) value = cf.get();
            codec.writeResponse( response, value, null );
        } catch( InvocationTargetException e ) {
            codec.writeResponse( response, null, e.getCause() );
        }

        return codec.readResponse( new ByteArrayInputStream( response.toByteArray() ), method );
    }

    @Test
    public void writeResponseResult() throws Exception {
        assertThat( codec.writeResponse( new ByteArrayOutputStream(), point( 1, 1, null ), null ) ).isTrue();
        assertThat( codec.writeResponse( new ByteArrayOutputStream(), null, null ) ).isTrue();
        assertThat( codec.writeResponse( new ByteArrayOutputStream(), service.line( point( 3, 0, null ) ), null ) ).isTrue();
        assertThat( codec.writeResponse( new ByteArrayOutputStream(), null, new IllegalStateException( "x" ) ) ).isFalse();
        assertThat( codec.writeResponse( new ByteArrayOutputStream(), service.brokenLine( point( 3, 0, null ) ), null ) ).isFalse();
        assertThat( codec.writeResponse( new ByteArrayOutputStream(), "not a native value", null ) ).isFalse();
    }

    @Test
    public void registered() {
        assertThat( RemoteCodecs.find( "capnproto" ) ).containsInstanceOf( CapnProtoRemoteCodec.class );
        assertThat( RemoteCodecs.byContentType( "application/x-oap-remote-capnproto; charset=binary" ) ).containsInstanceOf( CapnProtoRemoteCodec.class );
    }

    @Test
    public void value() throws Exception {
        Result<Object, Throwable> result = call( "move", point( 1, 2, "a" ), point( 10, 20, null ) );

        assertThat( result.isSuccess() ).isTrue();
        TestProto.Point.Reader point = ( TestProto.Point.Reader ) result.successValue;
        assertThat( point.getX() ).isEqualTo( 11 );
        assertThat( point.getY() ).isEqualTo( 22 );
        assertThat( point.getLabel() ).isEqualTo( "a" );
    }

    @Test
    public void builder() throws Exception {
        Result<Object, Throwable> result = call( "toBuilder", TestProto.builder( 2, 3, "b" ) );

        assertThat( result.successValue ).isInstanceOf( TestProto.Point.Builder.class );
        assertThat( ( ( TestProto.Point.Builder ) result.successValue ).getX() ).isEqualTo( 20 );
    }

    @Test
    public void nullValue() throws Exception {
        assertThat( call( "same", ( Object ) null ).successValue ).isNull();
    }

    @Test
    public void voidMethod() throws Exception {
        Result<Object, Throwable> result = call( "fail", point( 0, 0, "x" ) );

        assertThat( result.isSuccess() ).isFalse();
        assertThat( result.failureValue ).isInstanceOf( IllegalStateException.class ).hasMessage( "fail x" );
    }

    @Test
    public void async() throws Exception {
        assertThat( ( ( TestProto.Point.Reader ) call( "async", point( 1, 1, null ) ).successValue ).getLabel() ).isEqualTo( "async" );
    }

    @Test
    @SuppressWarnings( "unchecked" )
    public void stream() throws Exception {
        try( Stream<TestProto.Point.Reader> stream = ( Stream<TestProto.Point.Reader> ) call( "line", point( 3, 0, null ) ).successValue ) {
            assertThat( stream.map( TestProto.Point.Reader::getLabel ) ).containsExactly( "p0", "p1", "p2" );
        }
        try( Stream<TestProto.Point.Reader> stream = ( Stream<TestProto.Point.Reader> ) call( "line", point( 0, 0, null ) ).successValue ) {
            assertThat( stream ).isEmpty();
        }
    }

    @Test
    @SuppressWarnings( "unchecked" )
    public void streamError() throws Exception {
        Stream<TestProto.Point.Reader> stream = ( Stream<TestProto.Point.Reader> ) call( "brokenLine", point( 3, 0, null ) ).successValue;
        var iterator = stream.iterator();

        assertThat( iterator.next().getLabel() ).isEqualTo( "p0" );
        assertThatThrownBy( iterator::hasNext ).isInstanceOf( IllegalArgumentException.class ).hasMessage( "broken at 1" );
    }

    @Test
    public void unknownErrorType() {
        assertThat( oap.application.remote.RemoteErrors.recreate( "rust::Error", "boom" ) )
            .isInstanceOf( RemoteInvocationException.class )
            .hasMessage( "rust::Error: boom" );
        assertThat( oap.application.remote.RemoteErrors.recreate( "java.lang.String", "x" ) )
            .isInstanceOf( RemoteInvocationException.class );
        assertThat( oap.application.remote.RemoteErrors.recreate( "java.lang.OutOfMemoryError", "x" ) )
            .isExactlyInstanceOf( RemoteInvocationException.class )
            .hasMessage( "java.lang.OutOfMemoryError: x" );
        assertThat( oap.application.remote.RemoteErrors.recreate( "java.io.IOException", "x" ) )
            .isExactlyInstanceOf( RemoteInvocationException.class );
        assertThat( oap.application.remote.RemoteErrors.recreate( "java.lang.IllegalStateException", "x" ) )
            .isExactlyInstanceOf( IllegalStateException.class )
            .hasMessage( "x" );
    }

    @Test
    public void validate() {
        assertThat( codec.validate( PointService.class ) ).isEmpty();
        assertThat( codec.validate( InvalidService.class ) ).containsExactlyInAnyOrder(
            "remote codec 'capnproto': " + InvalidService.class.getName() + "#text parameter type java.lang.String is not supported",
            "remote codec 'capnproto': " + InvalidService.class.getName() + "#text return type java.lang.String is not supported",
            "remote codec 'capnproto': overloaded method " + InvalidService.class.getName() + "#over is not supported",
            "remote codec 'capnproto': " + InvalidService.class.getName() + "#list return type java.util.stream.Stream<java.lang.Integer> is not supported"
        );
    }

    public interface InvalidService {
        String text( String value );

        void over( TestProto.Point.Reader a );

        void over( TestProto.Point.Reader a, TestProto.Point.Reader b );

        Stream<Integer> list();

        default String local() {
            return "local";
        }
    }
}
