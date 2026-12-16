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

import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

public class TlsHandshakeSnifferTest {
    private static final int HANDSHAKE = 22;
    private static final int CHANGE_CIPHER_SPEC = 20;
    private static final int APPLICATION_DATA = 23;
    private static final int X25519 = 0x001d;
    private static final int SECP384R1 = 0x0018;
    private static final byte[] TLS13 = extension( 0x002b, bytes( 0x03, 0x04 ) );
    private static final byte[] PRE_SHARED_KEY = extension( 0x0029, bytes( 0x00, 0x00 ) );
    private static final byte[] HELLO_RETRY_REQUEST_RANDOM =
        HexFormat.of().parseHex( "cf21ad74e59a6111be1d8c021e65b891c2a211167abb8c5e079e09e2c8a8339c" );

    @Test
    public void testTls13KeyShare() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        feed( sniffer, record( HANDSHAKE, serverHello( TLS13, keyShare( X25519 ) ) ) );

        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isEqualTo( "x25519" );
        assertThat( sniffer.resumed() ).isFalse();
    }

    @Test
    public void testTls13Resumption() {
        // psk_dhe_ke
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();
        feed( sniffer, record( HANDSHAKE, serverHello( TLS13, keyShare( X25519 ), PRE_SHARED_KEY ) ) );
        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isEqualTo( "x25519" );
        assertThat( sniffer.resumed() ).isTrue();

        // psk_ke
        TlsHandshakeSniffer pskOnly = new TlsHandshakeSniffer();
        feed( pskOnly, record( HANDSHAKE, serverHello( PRE_SHARED_KEY, TLS13 ) ) );
        assertThat( pskOnly.isDone() ).isTrue();
        assertThat( pskOnly.namedGroup() ).isNull();
        assertThat( pskOnly.resumed() ).isTrue();
    }

    @Test
    public void testHelloRetryRequest() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        // HelloRetryRequest: selected_group only, then the compatibility CCS
        feed( sniffer, concat( record( HANDSHAKE, helloRetryRequest( SECP384R1 ) ), record( CHANGE_CIPHER_SPEC, bytes( 1 ) ) ) );
        assertThat( sniffer.isDone() ).isFalse();
        assertThat( sniffer.namedGroup() ).isEqualTo( "secp384r1" );

        feed( sniffer, concat( record( HANDSHAKE, serverHello( TLS13, keyShare( SECP384R1 ), PRE_SHARED_KEY ) ), record( APPLICATION_DATA, new byte[50] ) ) );
        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isEqualTo( "secp384r1" );
        assertThat( sniffer.resumed() ).isTrue();
    }

    @Test
    public void testTls12Resumption() {
        // ServerHello, NewSessionTicket ( the ticket is renewed ), CCS, encrypted Finished
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();
        feed( sniffer, concat( record( HANDSHAKE, concat( serverHello( extension( 0x0023, new byte[0] ) ), handshake( 4, new byte[200] ) ) ),
            record( CHANGE_CIPHER_SPEC, bytes( 1 ) ), record( HANDSHAKE, new byte[40] ) ) );

        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isNull();
        assertThat( sniffer.resumed() ).isTrue();
    }

    @Test
    public void testServerHelloSplitAcrossRecordsAndCalls() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();
        byte[] message = serverHello( keyShare( 0x11ec ) );
        int half = message.length / 2;

        feed( sniffer, record( HANDSHAKE, Arrays.copyOfRange( message, 0, 3 ) ) );
        assertThat( sniffer.isDone() ).isFalse();
        feed( sniffer, concat( record( HANDSHAKE, Arrays.copyOfRange( message, 3, half ) ), record( HANDSHAKE, Arrays.copyOfRange( message, half, message.length ) ) ) );

        assertThat( sniffer.namedGroup() ).isEqualTo( "X25519MLKEM768" );
    }

    @Test
    public void testTls12ServerKeyExchange() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        feed( sniffer, record( HANDSHAKE, serverHello( extension( 0xff01, bytes( 0x00 ) ) ) ) );
        assertThat( sniffer.isDone() ).isFalse();
        feed( sniffer, record( HANDSHAKE, handshake( 11, new byte[3000] ) ) );
        assertThat( sniffer.isDone() ).isFalse();
        feed( sniffer, record( HANDSHAKE, concat( handshake( 12, concat( bytes( 3, 0x00, SECP384R1, 97 ), new byte[97] ) ), handshake( 14, new byte[0] ) ) ) );

        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isEqualTo( "secp384r1" );
        assertThat( sniffer.resumed() ).isFalse();
    }

    @Test
    public void testUnknownGroup() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        feed( sniffer, record( HANDSHAKE, serverHello( keyShare( 0x1234 ) ) ) );

        assertThat( sniffer.namedGroup() ).isEqualTo( "0x1234" );
    }

    @Test
    public void testNoKeyExchange() {
        // TLSv1.2 abbreviated handshake: ServerHello, ChangeCipherSpec, encrypted Finished
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        feed( sniffer, concat( record( HANDSHAKE, serverHello() ), record( CHANGE_CIPHER_SPEC, bytes( 1 ) ), record( HANDSHAKE, new byte[40] ) ) );

        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isNull();
        assertThat( sniffer.resumed() ).isTrue();
    }

    @Test
    public void testDheServerKeyExchange() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        feed( sniffer, concat( record( HANDSHAKE, serverHello() ), record( HANDSHAKE, handshake( 12, concat( bytes( 0x01, 0x00 ), new byte[256] ) ) ) ) );

        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isNull();
    }

    @Test
    public void testServerHelloDoneWithoutKeyExchange() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();

        feed( sniffer, record( HANDSHAKE, concat( serverHello(), handshake( 14, new byte[0] ) ) ) );

        assertThat( sniffer.isDone() ).isTrue();
        assertThat( sniffer.namedGroup() ).isNull();
    }

    @Test
    public void testMalformed() {
        // the record length is beyond the data
        TlsHandshakeSniffer truncatedRecord = new TlsHandshakeSniffer();
        feed( truncatedRecord, Arrays.copyOf( record( HANDSHAKE, serverHello( keyShare( X25519 ) ) ), 20 ) );
        assertThat( truncatedRecord.isDone() ).isTrue();
        assertThat( truncatedRecord.namedGroup() ).isNull();

        // the key_share extension length is beyond the message
        TlsHandshakeSniffer truncatedExtension = new TlsHandshakeSniffer();
        feed( truncatedExtension, record( HANDSHAKE, serverHello( bytes( 0x00, 0x33, 0x00, 0x01, 0x00 ) ) ) );
        assertThat( truncatedExtension.isDone() ).isTrue();
        assertThat( truncatedExtension.namedGroup() ).isNull();

        // the ServerHello is too short
        TlsHandshakeSniffer shortServerHello = new TlsHandshakeSniffer();
        feed( shortServerHello, record( HANDSHAKE, handshake( 2, new byte[10] ) ) );
        assertThat( shortServerHello.isDone() ).isTrue();
        assertThat( shortServerHello.namedGroup() ).isNull();

        TlsHandshakeSniffer tooLarge = new TlsHandshakeSniffer();
        feed( tooLarge, record( HANDSHAKE, bytes( 2, 0x01, 0x00, 0x00 ) ) );
        assertThat( tooLarge.isDone() ).isTrue();
    }

    @Test
    public void testBufferRange() {
        TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();
        byte[] record = record( HANDSHAKE, serverHello( keyShare( SECP384R1 ) ) );
        ByteBuffer buffer = ByteBuffer.allocateDirect( record.length + 20 );
        buffer.position( 7 );
        buffer.put( record );

        sniffer.records( buffer, 7, 7 + record.length );

        assertThat( sniffer.namedGroup() ).isEqualTo( "secp384r1" );
        assertThat( buffer.position() ).isEqualTo( 7 + record.length );
    }

    private static void feed( TlsHandshakeSniffer sniffer, byte[] data ) {
        sniffer.records( ByteBuffer.wrap( data ), 0, data.length );
    }

    /**
     * TLSv1.2 version, zero random, 32 bytes session id, TLS_AES_128_GCM_SHA256, no compression
     */
    private static byte[] serverHello( byte[]... extensions ) {
        byte[] head = concat( bytes( 0x03, 0x03 ), new byte[32], bytes( 32 ), new byte[32], bytes( 0x13, 0x01, 0x00 ) );
        if( extensions.length == 0 ) return handshake( 2, head );

        byte[] all = concat( extensions );
        return handshake( 2, concat( head, u16( all.length ), all ) );
    }

    private static byte[] helloRetryRequest( int selectedGroup ) {
        byte[] extensions = concat( TLS13, extension( 0x0033, u16( selectedGroup ) ) );
        return handshake( 2, concat( bytes( 0x03, 0x03 ), HELLO_RETRY_REQUEST_RANDOM, bytes( 0 ), bytes( 0x13, 0x01, 0x00 ), u16( extensions.length ), extensions ) );
    }

    private static byte[] keyShare( int group ) {
        return extension( 0x0033, concat( u16( group ), u16( 32 ), new byte[32] ) );
    }

    private static byte[] extension( int type, byte[] data ) {
        return concat( u16( type ), u16( data.length ), data );
    }

    private static byte[] handshake( int type, byte[] body ) {
        return concat( bytes( type, ( body.length >> 16 ) & 0xff, ( body.length >> 8 ) & 0xff, body.length & 0xff ), body );
    }

    private static byte[] record( int type, byte[] fragment ) {
        return concat( bytes( type, 0x03, 0x03 ), u16( fragment.length ), fragment );
    }

    /**
     * a value > 0xff is written as 2 bytes
     */
    private static byte[] bytes( int... values ) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for( int value : values ) {
            if( value > 0xff ) out.writeBytes( u16( value ) );
            else out.write( value );
        }
        return out.toByteArray();
    }

    private static byte[] u16( int value ) {
        return new byte[] { ( byte ) ( value >> 8 ), ( byte ) value };
    }

    private static byte[] concat( byte[]... parts ) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for( byte[] part : parts ) out.writeBytes( part );
        return out.toByteArray();
    }
}
