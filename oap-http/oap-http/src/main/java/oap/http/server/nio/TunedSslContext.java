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

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContextSpi;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import java.security.SecureRandom;
import java.util.function.Consumer;

/**
 * An initialized SSLContext whose every new SSLEngine is passed to the configurator
 * ( protocols, cipher suites, named groups ). Undertow creates the engine per accepted connection
 * and leaves its parameters alone when the xnio SSL_ENABLED_* options are not set.
 * The engine is wrapped into {@link HandshakeSniffingSslEngine} ( the negotiated named group for the nio_ssl_connections metric ).
 * The session contexts ( session cache, session ticket keys ) are the delegate's ones.
 */
final class TunedSslContext {
    private TunedSslContext() {
    }

    static SSLContext wrap( SSLContext delegate, Consumer<SSLEngine> configurator ) {
        return new SSLContext( new Spi( delegate, configurator ), delegate.getProvider(), delegate.getProtocol() ) {};
    }

    private static final class Spi extends SSLContextSpi {
        private final SSLContext delegate;
        private final Consumer<SSLEngine> configurator;

        private Spi( SSLContext delegate, Consumer<SSLEngine> configurator ) {
            this.delegate = delegate;
            this.configurator = configurator;
        }

        @Override
        protected void engineInit( KeyManager[] km, TrustManager[] tm, SecureRandom sr ) {
            throw new UnsupportedOperationException( "already initialized" );
        }

        @Override
        protected SSLSocketFactory engineGetSocketFactory() {
            return delegate.getSocketFactory();
        }

        @Override
        protected SSLServerSocketFactory engineGetServerSocketFactory() {
            return delegate.getServerSocketFactory();
        }

        @Override
        protected SSLEngine engineCreateSSLEngine() {
            SSLEngine engine = delegate.createSSLEngine();
            configurator.accept( engine );
            return new HandshakeSniffingSslEngine( engine );
        }

        @Override
        protected SSLEngine engineCreateSSLEngine( String host, int port ) {
            SSLEngine engine = delegate.createSSLEngine( host, port );
            configurator.accept( engine );
            return new HandshakeSniffingSslEngine( engine );
        }

        @Override
        protected SSLSessionContext engineGetServerSessionContext() {
            return delegate.getServerSessionContext();
        }

        @Override
        protected SSLSessionContext engineGetClientSessionContext() {
            return delegate.getClientSessionContext();
        }

        @Override
        protected SSLParameters engineGetDefaultSSLParameters() {
            return delegate.getDefaultSSLParameters();
        }

        @Override
        protected SSLParameters engineGetSupportedSSLParameters() {
            return delegate.getSupportedSSLParameters();
        }
    }
}
