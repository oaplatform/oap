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

import oap.application.remote.RemoteRequest;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Size-prefixed messages assembled by hand from the FlatBuffers binary format and remote.fbs field ids.
 * Guards the hand-written {@link RemoteFbs}.
 */
public class RemoteFbsGoldenTest {
    /**
     * {@code Request{ version: 1, service: "m.s", method: "get", arguments: [ { name: "a" } ] }}
     */
    private static final String REQUEST = ""
        + "54000000"                                  // size prefix: 84 bytes
        + "10000000"                                  //  0: root table at 16
        + "0c00" + "1400" + "0400" + "0800" + "0c00" + "1000" //  4: Request vtable: 12 bytes, table 20 bytes, fields at 4, 8, 12, 16
        + "0c000000"                                  // 16: Request: vtable at 16 - 12
        + "0100" + "0000"                             // 20: version = 1, padding
        + "24000000"                                  // 24: service -> 60
        + "28000000"                                  // 28: method -> 68
        + "04000000"                                  // 32: arguments -> 36
        + "01000000"                                  // 36: vector length 1
        + "0c000000"                                  // 40: arguments[0] -> 52
        + "0800" + "0800" + "0400" + "0000"           // 44: Argument vtable: 8 bytes, table 8 bytes, name at 4, no value
        + "08000000"                                  // 52: Argument: vtable at 52 - 8
        + "14000000"                                  // 56: name -> 76
        + "03000000" + "6d2e7300"                     // 60: "m.s"
        + "03000000" + "67657400"                     // 68: "get"
        + "01000000" + "61000000";                    // 76: "a"

    /**
     * {@code Response{ kind: Error, error: { type: "E", message: "m" } }}
     */
    private static final String RESPONSE_ERROR = ""
        + "40000000"                                  // size prefix: 64 bytes
        + "10000000"                                  //  0: root table at 16
        + "0a00" + "0c00" + "0400" + "0000" + "0800" + "0000" //  4: Response vtable: 10 bytes, table 12 bytes, kind at 4, no value, error at 8; padding
        + "0c000000"                                  // 16: Response: vtable at 16 - 12
        + "0300" + "0000"                             // 20: kind = Error (3), padding
        + "0c000000"                                  // 24: error -> 36
        + "0800" + "0c00" + "0400" + "0800"           // 28: Error vtable: 8 bytes, table 12 bytes, type at 4, message at 8
        + "08000000"                                  // 36: Error: vtable at 36 - 8
        + "08000000"                                  // 40: type -> 48
        + "0c000000"                                  // 44: message -> 56
        + "01000000" + "45000000"                     // 48: "E"
        + "01000000" + "6d000000";                    // 56: "m"

    private static DataInputStream input( String hex ) {
        return new DataInputStream( new ByteArrayInputStream( HexFormat.of().parseHex( hex ) ) );
    }

    @Test
    public void decodeRequest() throws IOException {
        RemoteFbs.Request request = RemoteFbs.Request.getRoot( FlatBuffersRemoteCodec.readMessage( input( REQUEST ) ) );

        assertThat( request.version() ).isEqualTo( 1 );
        assertThat( request.service() ).isEqualTo( "m.s" );
        assertThat( request.method() ).isEqualTo( "get" );
        assertThat( request.argumentsLength() ).isEqualTo( 1 );
        assertThat( request.arguments( 0 ).name() ).isEqualTo( "a" );
        assertThat( request.arguments( 0 ).value() ).isNull();

        RemoteRequest remoteRequest = new FlatBuffersRemoteCodec().readRequest( input( REQUEST ) );
        assertThat( remoteRequest.service() ).isEqualTo( "m.s" );
        assertThat( remoteRequest.method() ).isEqualTo( "get" );
    }

    @Test
    public void decodeResponseError() throws IOException {
        RemoteFbs.Response response = RemoteFbs.Response.getRoot( FlatBuffersRemoteCodec.readMessage( input( RESPONSE_ERROR ) ) );

        assertThat( response.kind() ).isEqualTo( RemoteFbs.Kind.ERROR );
        assertThat( response.value() ).isNull();
        assertThat( response.error().type() ).isEqualTo( "E" );
        assertThat( response.error().message() ).isEqualTo( "m" );
    }
}
