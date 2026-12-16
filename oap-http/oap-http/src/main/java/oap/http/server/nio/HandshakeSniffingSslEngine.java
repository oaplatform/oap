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

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.BiFunction;

/**
 * A server SSLEngine that reads the negotiated key exchange named group and the session resumption from its own outgoing
 * handshake records ( {@link TlsHandshakeSniffer} ), everything else is delegated.
 * The sniffer is dropped as soon as the server's plaintext handshake part is over: then wrap costs one field read.
 * SSLEngine is used by one thread at a time ( Undertow SslConduit ), {@link #namedGroup()} / {@link #resumed()} may be read by another one.
 */
final class HandshakeSniffingSslEngine extends SSLEngine {
    private final SSLEngine delegate;
    private TlsHandshakeSniffer sniffer = new TlsHandshakeSniffer();
    private volatile String namedGroup;
    private volatile boolean resumed;
    private BiFunction<SSLEngine, List<String>, String> selector;

    HandshakeSniffingSslEngine( SSLEngine delegate ) {
        super( delegate.getPeerHost(), delegate.getPeerPort() );
        this.delegate = delegate;
    }

    /**
     * the key exchange named group of the handshake, null = not ( yet ) known:
     * no key exchange ( TLSv1.2 session resumption, TLSv1.3 psk_ke ), DHE, client mode
     */
    String namedGroup() {
        return namedGroup;
    }

    /**
     * the handshake resumed a session ( TLSv1.3 pre_shared_key, TLSv1.2 abbreviated handshake )
     */
    boolean resumed() {
        return resumed;
    }

    @Override
    public SSLEngineResult wrap( ByteBuffer[] srcs, int offset, int length, ByteBuffer dst ) throws SSLException {
        TlsHandshakeSniffer s = sniffer;
        if( s == null ) return delegate.wrap( srcs, offset, length, dst );

        int position = dst.position();
        SSLEngineResult result = delegate.wrap( srcs, offset, length, dst );
        if( delegate.getUseClientMode() ) s.stop();
        else if( result.bytesProduced() > 0 ) {
            try {
                s.records( dst, position, position + result.bytesProduced() );
            } catch( RuntimeException e ) {
                s.stop();
            }
        }
        if( s.isDone() ) {
            namedGroup = s.namedGroup();
            resumed = s.resumed();
            sniffer = null;
        }
        return result;
    }

    @Override
    public SSLEngineResult unwrap( ByteBuffer src, ByteBuffer[] dsts, int offset, int length ) throws SSLException {
        return delegate.unwrap( src, dsts, offset, length );
    }

    @Override
    public Runnable getDelegatedTask() {
        return delegate.getDelegatedTask();
    }

    @Override
    public void closeInbound() throws SSLException {
        delegate.closeInbound();
    }

    @Override
    public boolean isInboundDone() {
        return delegate.isInboundDone();
    }

    @Override
    public void closeOutbound() {
        delegate.closeOutbound();
    }

    @Override
    public boolean isOutboundDone() {
        return delegate.isOutboundDone();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }

    @Override
    public String[] getEnabledCipherSuites() {
        return delegate.getEnabledCipherSuites();
    }

    @Override
    public void setEnabledCipherSuites( String[] suites ) {
        delegate.setEnabledCipherSuites( suites );
    }

    @Override
    public String[] getSupportedProtocols() {
        return delegate.getSupportedProtocols();
    }

    @Override
    public String[] getEnabledProtocols() {
        return delegate.getEnabledProtocols();
    }

    @Override
    public void setEnabledProtocols( String[] protocols ) {
        delegate.setEnabledProtocols( protocols );
    }

    @Override
    public SSLSession getSession() {
        return delegate.getSession();
    }

    @Override
    public SSLSession getHandshakeSession() {
        return delegate.getHandshakeSession();
    }

    @Override
    public void beginHandshake() throws SSLException {
        delegate.beginHandshake();
    }

    @Override
    public SSLEngineResult.HandshakeStatus getHandshakeStatus() {
        return delegate.getHandshakeStatus();
    }

    @Override
    public void setUseClientMode( boolean mode ) {
        delegate.setUseClientMode( mode );
    }

    @Override
    public boolean getUseClientMode() {
        return delegate.getUseClientMode();
    }

    @Override
    public void setNeedClientAuth( boolean need ) {
        delegate.setNeedClientAuth( need );
    }

    @Override
    public boolean getNeedClientAuth() {
        return delegate.getNeedClientAuth();
    }

    @Override
    public void setWantClientAuth( boolean want ) {
        delegate.setWantClientAuth( want );
    }

    @Override
    public boolean getWantClientAuth() {
        return delegate.getWantClientAuth();
    }

    @Override
    public void setEnableSessionCreation( boolean flag ) {
        delegate.setEnableSessionCreation( flag );
    }

    @Override
    public boolean getEnableSessionCreation() {
        return delegate.getEnableSessionCreation();
    }

    @Override
    public SSLParameters getSSLParameters() {
        return delegate.getSSLParameters();
    }

    @Override
    public void setSSLParameters( SSLParameters params ) {
        delegate.setSSLParameters( params );
    }

    @Override
    public String getApplicationProtocol() {
        return delegate.getApplicationProtocol();
    }

    @Override
    public String getHandshakeApplicationProtocol() {
        return delegate.getHandshakeApplicationProtocol();
    }

    /**
     * the selector gets this engine, not the delegate ( ALPN providers may keep the per-engine state )
     */
    @Override
    public void setHandshakeApplicationProtocolSelector( BiFunction<SSLEngine, List<String>, String> selector ) {
        this.selector = selector;
        delegate.setHandshakeApplicationProtocolSelector( selector == null ? null : ( engine, protocols ) -> selector.apply( this, protocols ) );
    }

    @Override
    public BiFunction<SSLEngine, List<String>, String> getHandshakeApplicationProtocolSelector() {
        return selector;
    }

    @Override
    public String toString() {
        return delegate.toString();
    }
}
