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
import oap.application.remote.RemoteCodecs;
import oap.application.remote.RemoteRequest;
import oap.util.Result;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static oap.application.remote.flatbuffers.Point.point;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FlatBuffersRemoteCodecTest {
    private final FlatBuffersRemoteCodec codec = new FlatBuffersRemoteCodec();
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
            if( value instanceof CompletableFuture<?> cf ) value = cf.get();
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
        assertThat( RemoteCodecs.find( "flatbuffers" ) ).containsInstanceOf( FlatBuffersRemoteCodec.class );
        assertThat( RemoteCodecs.byContentType( "Application/X-OAP-Remote-FlatBuffers" ) ).containsInstanceOf( FlatBuffersRemoteCodec.class );
    }

    @Test
    public void value() throws Exception {
        Result<Object, Throwable> result = call( "move", point( 1, 2, "a" ), point( 10, 20, null ) );

        assertThat( result.isSuccess() ).isTrue();
        Point point = ( Point ) result.successValue;
        assertThat( point.x() ).isEqualTo( 11 );
        assertThat( point.y() ).isEqualTo( 22 );
        assertThat( point.label() ).isEqualTo( "a" );
    }

    @Test
    public void nullValue() throws Exception {
        assertThat( call( "same", ( Object ) null ).successValue ).isNull();
    }

    @Test
    public void sizePrefixedValue() throws Exception {
        FlatBufferBuilder builder = new FlatBufferBuilder( 64 );
        builder.finishSizePrefixed( Point.createPoint( builder, 7, 8, builder.createString( "sp" ) ) );
        ByteBuffer bb = builder.dataBuffer();
        Point sizePrefixed = new Point().__assign( bb.getInt( bb.position() + 4 ) + bb.position() + 4, bb );

        assertThat( ( ( Point ) call( "same", sizePrefixed ).successValue ).label() ).isEqualTo( "sp" );
    }

    @Test
    public void notRootTable() {
        Point point = point( 1, 2, "a" );
        Point shifted = new Point().__assign( 8, point.getByteBuffer() );

        assertThatThrownBy( () -> FlatBuffersRemoteCodec.valueBuffer( shifted ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "must be the root table" );
    }

    @Test
    public void error() throws Exception {
        Result<Object, Throwable> result = call( "fail", point( 0, 0, "x" ) );

        assertThat( result.isSuccess() ).isFalse();
        assertThat( result.failureValue ).isInstanceOf( IllegalStateException.class ).hasMessage( "fail x" );
    }

    @Test
    public void async() throws Exception {
        assertThat( ( ( Point ) call( "async", point( 1, 1, null ) ).successValue ).label() ).isEqualTo( "async" );
    }

    @Test
    @SuppressWarnings( "unchecked" )
    public void stream() throws Exception {
        try( Stream<Point> stream = ( Stream<Point> ) call( "line", point( 3, 0, null ) ).successValue ) {
            assertThat( stream.map( Point::label ) ).containsExactly( "p0", "p1", "p2" );
        }
        try( Stream<Point> stream = ( Stream<Point> ) call( "line", point( 0, 0, null ) ).successValue ) {
            assertThat( stream ).isEmpty();
        }
    }

    @Test
    @SuppressWarnings( "unchecked" )
    public void streamError() throws Exception {
        Stream<Point> stream = ( Stream<Point> ) call( "brokenLine", point( 3, 0, null ) ).successValue;
        var iterator = stream.iterator();

        assertThat( iterator.next().label() ).isEqualTo( "p0" );
        assertThatThrownBy( iterator::hasNext ).isInstanceOf( IllegalArgumentException.class ).hasMessage( "broken at 1" );
    }

    @Test
    public void validate() {
        assertThat( codec.validate( PointService.class ) ).isEmpty();
        assertThat( codec.validate( InvalidService.class ) ).containsExactlyInAnyOrder(
            "remote codec 'flatbuffers': " + InvalidService.class.getName() + "#text parameter type java.lang.String is not supported",
            "remote codec 'flatbuffers': " + InvalidService.class.getName() + "#text return type java.lang.String is not supported",
            "remote codec 'flatbuffers': overloaded method " + InvalidService.class.getName() + "#over is not supported"
        );
    }

    public interface InvalidService {
        String text( String value );

        void over( Point a );

        void over( Point a, Point b );
    }
}
