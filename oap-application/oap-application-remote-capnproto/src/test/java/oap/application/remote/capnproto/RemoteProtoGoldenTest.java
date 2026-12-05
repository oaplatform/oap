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

import org.capnproto.MessageBuilder;
import org.capnproto.MessageReader;
import org.capnproto.Serialize;
import org.capnproto.StructList;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Messages assembled by hand from the Cap'n Proto encoding spec and the layout of remote.capnp
 * (field offsets as computed by the schema compiler). Guards the hand-written {@link RemoteProto}.
 */
public class RemoteProtoGoldenTest {
    /**
     * {@code Request( version = 1, service = "m.s", method = "get", arguments = [ ( name = "a" ) ] )}
     */
    private static final String REQUEST = ""
        + "00000000" + "0b000000"  // segment table: 1 segment, 11 words
        + "00000000" + "01000300"  // root: struct, offset 0, data 1 word, 3 pointers
        + "01000000" + "00000000"  // version = 1
        + "09000000" + "22000000"  // service: list, offset 2, bytes, 4 elements
        + "09000000" + "22000000"  // method: list, offset 2, bytes, 4 elements
        + "09000000" + "17000000"  // arguments: list, offset 2, composite, 2 words
        + "6d2e7300" + "00000000"  // "m.s"
        + "67657400" + "00000000"  // "get"
        + "04000000" + "00000200"  // tag: 1 element, data 0 words, 2 pointers
        + "05000000" + "12000000"  // arguments[0].name: list, offset 1, bytes, 2 elements
        + "00000000" + "00000000"  // arguments[0].value: null
        + "61000000" + "00000000"; // "a"

    /**
     * {@code Response( kind = error, error = ( type = "E", message = "m" ) )}
     */
    private static final String RESPONSE_ERROR = ""
        + "00000000" + "08000000"  // segment table: 1 segment, 8 words
        + "00000000" + "01000200"  // root: struct, offset 0, data 1 word, 2 pointers
        + "03000000" + "00000000"  // kind = error (3)
        + "00000000" + "00000000"  // value: null
        + "00000000" + "00000200"  // error: struct, offset 0, data 0 words, 2 pointers
        + "05000000" + "12000000"  // error.type: list, offset 1, bytes, 2 elements
        + "05000000" + "12000000"  // error.message: list, offset 1, bytes, 2 elements
        + "45000000" + "00000000"  // "E"
        + "6d000000" + "00000000"; // "m"

    /**
     * {@code Response( kind = value, value = Point( x = 1, y = 2 ) )}
     */
    private static final String RESPONSE_VALUE = ""
        + "00000000" + "06000000"  // segment table: 1 segment, 6 words
        + "00000000" + "01000200"  // root: struct, offset 0, data 1 word, 2 pointers
        + "00000000" + "00000000"  // kind = value (0)
        + "04000000" + "01000100"  // value: struct, offset 1, data 1 word, 1 pointer
        + "00000000" + "00000000"  // error: null
        + "01000000" + "02000000"  // x = 1, y = 2
        + "00000000" + "00000000"; // label: null

    private static byte[] bytes( MessageBuilder message ) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Serialize.write( Channels.newChannel( out ), message );
        return out.toByteArray();
    }

    private static MessageReader read( String hex ) throws IOException {
        return Serialize.read( ByteBuffer.wrap( HexFormat.of().parseHex( hex ) ) );
    }

    @Test
    public void encodeRequest() throws IOException {
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Request.Builder request = message.initRoot( RemoteProto.Request.factory );
        request.setVersion( 1 );
        request.setService( "m.s" );
        request.setMethod( "get" );
        request.initArguments( 1 ).get( 0 ).setName( "a" );

        assertThat( HexFormat.of().formatHex( bytes( message ) ) ).isEqualTo( REQUEST );
    }

    @Test
    public void decodeRequest() throws IOException {
        RemoteProto.Request.Reader request = read( REQUEST ).getRoot( RemoteProto.Request.factory );

        assertThat( request.getVersion() ).isEqualTo( 1 );
        assertThat( request.getService() ).isEqualTo( "m.s" );
        assertThat( request.getMethod() ).isEqualTo( "get" );
        StructList.Reader<RemoteProto.Argument.Reader> arguments = request.getArguments();
        assertThat( arguments.size() ).isEqualTo( 1 );
        assertThat( arguments.get( 0 ).getName() ).isEqualTo( "a" );
        assertThat( arguments.get( 0 ).getValue().isNull() ).isTrue();
    }

    @Test
    public void encodeResponseError() throws IOException {
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Response.Builder response = message.initRoot( RemoteProto.Response.factory );
        response.setKind( RemoteProto.Kind.ERROR );
        RemoteProto.Error.Builder error = response.initError();
        error.setType( "E" );
        error.setMessage( "m" );

        assertThat( HexFormat.of().formatHex( bytes( message ) ) ).isEqualTo( RESPONSE_ERROR );
    }

    @Test
    public void decodeResponseError() throws IOException {
        RemoteProto.Response.Reader response = read( RESPONSE_ERROR ).getRoot( RemoteProto.Response.factory );

        assertThat( response.getKind() ).isEqualTo( RemoteProto.Kind.ERROR );
        assertThat( response.getValue().isNull() ).isTrue();
        assertThat( response.getError().getType() ).isEqualTo( "E" );
        assertThat( response.getError().getMessage() ).isEqualTo( "m" );
    }

    @Test
    public void encodeResponseValue() throws IOException {
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Response.Builder response = message.initRoot( RemoteProto.Response.factory );
        response.setKind( RemoteProto.Kind.VALUE );
        CapnProtoRemoteCodec.setValue( response.getValue(), TestProto.point( 1, 2, null ) );

        assertThat( HexFormat.of().formatHex( bytes( message ) ) ).isEqualTo( RESPONSE_VALUE );
    }

    @Test
    public void decodeResponseValue() throws IOException {
        RemoteProto.Response.Reader response = read( RESPONSE_VALUE ).getRoot( RemoteProto.Response.factory );

        assertThat( response.getKind() ).isEqualTo( RemoteProto.Kind.VALUE );
        TestProto.Point.Reader point = ( TestProto.Point.Reader ) CapnProtoRemoteCodec.getValue( response.getValue(), TestProto.Point.Reader.class );
        assertThat( point.getX() ).isEqualTo( 1 );
        assertThat( point.getY() ).isEqualTo( 2 );
        assertThat( point.getLabel() ).isNull();
        assertThat( response.hasError() ).isFalse();
    }
}
