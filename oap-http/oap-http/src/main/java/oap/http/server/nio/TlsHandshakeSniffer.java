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

package oap.http.server.nio;

import java.nio.ByteBuffer;

/**
 * Reads the key exchange named group from the server's plaintext TLS handshake records
 * ( JSSE has no API for the negotiated group ):
 * TLSv1.3 - the key_share extension of the ServerHello ( HelloRetryRequest: selected_group, the same as the final one ),
 * TLSv1.2 - the named_curve of the ECDHE ServerKeyExchange.
 * Stops at the first non-handshake record ( ChangeCipherSpec, encrypted records ), at ServerHelloDone or on malformed input.
 * Records must be whole ( SSLEngine.wrap produces whole records ), handshake messages may span records and calls.
 * Not thread-safe.
 */
final class TlsHandshakeSniffer {
    static final int MAX_SERVER_HELLO = 16 * 1024;

    private static final int RECORD_HEADER = 5;
    private static final int CONTENT_HANDSHAKE = 22;
    private static final int HANDSHAKE_HEADER = 4;
    private static final int SERVER_HELLO = 2;
    private static final int SERVER_KEY_EXCHANGE = 12;
    private static final int SERVER_HELLO_DONE = 14;
    private static final int EXTENSION_KEY_SHARE = 0x0033;
    private static final int CURVE_TYPE_NAMED_CURVE = 3;
    private static final int RANDOM = 32;

    private final byte[] header = new byte[HANDSHAKE_HEADER];
    private int headerLength;
    private int messageType;
    private int bodyRemaining;
    /**
     * the collected body of the current message, null = skipped
     */
    private byte[] body;
    private int bodyLength;
    private boolean done;
    private String namedGroup;

    static String groupName( int id ) {
        return switch( id ) {
            case 0x0017 -> "secp256r1";
            case 0x0018 -> "secp384r1";
            case 0x0019 -> "secp521r1";
            case 0x001d -> "x25519";
            case 0x001e -> "x448";
            case 0x0100 -> "ffdhe2048";
            case 0x0101 -> "ffdhe3072";
            case 0x0102 -> "ffdhe4096";
            case 0x0103 -> "ffdhe6144";
            case 0x0104 -> "ffdhe8192";
            case 0x11eb -> "SecP256r1MLKEM768";
            case 0x11ec -> "X25519MLKEM768";
            case 0x11ed -> "SecP384r1MLKEM1024";
            default -> String.format( "0x%04x", id );
        };
    }

    boolean isDone() {
        return done;
    }

    /**
     * null = not found
     */
    String namedGroup() {
        return namedGroup;
    }

    void stop() {
        done = true;
        body = null;
    }

    /**
     * whole TLS records in [from, to) of the buffer, absolute access: the buffer position and limit are not changed
     */
    void records( ByteBuffer buffer, int from, int to ) {
        int position = from;
        while( !done && position < to ) {
            if( to - position < RECORD_HEADER ) {
                stop();
                return;
            }
            int type = u8( buffer.get( position ) );
            int length = u16( buffer.get( position + 3 ), buffer.get( position + 4 ) );
            int start = position + RECORD_HEADER;
            if( type != CONTENT_HANDSHAKE || length > to - start ) {
                stop();
                return;
            }
            handshake( buffer, start, start + length );
            position = start + length;
        }
    }

    private void handshake( ByteBuffer buffer, int from, int to ) {
        int position = from;
        while( !done && position < to ) {
            if( headerLength < HANDSHAKE_HEADER ) {
                header[headerLength++] = buffer.get( position++ );
                if( headerLength == HANDSHAKE_HEADER ) startMessage();
                continue;
            }

            int n = Math.min( bodyRemaining, to - position );
            if( body != null ) {
                int copy = Math.min( n, body.length - bodyLength );
                buffer.get( position, body, bodyLength, copy );
                bodyLength += copy;
            }
            position += n;
            bodyRemaining -= n;
            if( bodyRemaining == 0 ) endMessage();
        }
    }

    private void startMessage() {
        messageType = u8( header[0] );
        int length = ( u8( header[1] ) << 16 ) | ( u8( header[2] ) << 8 ) | u8( header[3] );

        switch( messageType ) {
            case SERVER_HELLO -> {
                if( length > MAX_SERVER_HELLO ) {
                    stop();
                    return;
                }
                body = new byte[length];
            }
            case SERVER_KEY_EXCHANGE -> body = new byte[Math.min( length, 3 )];
            case SERVER_HELLO_DONE -> {
                stop();
                return;
            }
            default -> body = null;
        }
        bodyLength = 0;
        bodyRemaining = length;
        if( length == 0 ) endMessage();
    }

    private void endMessage() {
        byte[] message = body;
        int length = bodyLength;
        headerLength = 0;
        body = null;

        if( message == null ) return;
        if( messageType == SERVER_HELLO ) serverHello( message, length );
        else if( messageType == SERVER_KEY_EXCHANGE ) serverKeyExchange( message, length );
    }

    /**
     * version(2) random(32) session_id(1+n) cipher_suite(2) compression(1) extensions(2+n): type(2) length(2) data
     */
    private void serverHello( byte[] message, int length ) {
        int position = 2 + RANDOM;
        if( position >= length ) {
            stop();
            return;
        }
        position += 1 + u8( message[position] );
        position += 2 + 1;
        if( position + 2 > length ) return; // no extensions: TLSv1.2, ServerKeyExchange follows

        int end = Math.min( position + 2 + u16( message[position], message[position + 1] ), length );
        position += 2;
        while( position + 4 <= end ) {
            int type = u16( message[position], message[position + 1] );
            int extensionLength = u16( message[position + 2], message[position + 3] );
            position += 4;
            if( type == EXTENSION_KEY_SHARE ) {
                if( extensionLength >= 2 && position + 2 <= end ) found( u16( message[position], message[position + 1] ) );
                else stop();
                return;
            }
            position += extensionLength;
        }
        // TLSv1.2: ServerKeyExchange follows, TLSv1.3 without key_share ( psk_ke ): the next records are encrypted
    }

    /**
     * ECDHE: curve_type(1) = named_curve, named_curve(2); else ( DHE ) no group
     */
    private void serverKeyExchange( byte[] message, int length ) {
        if( length >= 3 && u8( message[0] ) == CURVE_TYPE_NAMED_CURVE ) found( u16( message[1], message[2] ) );
        else stop();
    }

    private void found( int id ) {
        namedGroup = groupName( id );
        stop();
    }

    private static int u8( byte b ) {
        return b & 0xff;
    }

    private static int u16( byte high, byte low ) {
        return ( u8( high ) << 8 ) | u8( low );
    }
}
