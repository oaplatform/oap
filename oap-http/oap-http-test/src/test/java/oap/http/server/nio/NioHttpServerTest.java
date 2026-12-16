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

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import oap.http.Http;
import oap.http.client.OapHttpClient;
import oap.http.server.nio.handlers.BlockingReadTimeoutHandler;
import oap.http.server.nio.handlers.CompressionNioHandler;
import oap.http.server.nio.handlers.KeepaliveRequestsHandler;
import oap.http.server.nio.health.HealthHttpHandler;
import oap.io.Resources;
import oap.metrics.MetricsFixture;
import oap.testng.Fixtures;
import oap.testng.Ports;
import oap.util.Dates;
import org.eclipse.jetty.client.transport.HttpClientTransportDynamic;
import org.eclipse.jetty.io.ClientConnector;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.testng.annotations.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static oap.http.Http.Headers.CONNECTION;
import static oap.http.Http.Headers.DATE;
import static oap.http.test.HttpAsserts.assertGet;
import static oap.testng.Asserts.assertEventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class NioHttpServerTest extends Fixtures {
    private static final String[] TLS13 = { "TLSv1.3" };

    private final MetricsFixture metrics = fixture( new MetricsFixture() );

    @Test
    public void testResponseHeaders() throws IOException {
        int port = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( port ) ) ) {
            httpServer.start();

            assertGet( "http://localhost:" + port + "/" )
                .hasHeadersSize( 3 )
                .containsHeader( DATE )
                .containsHeader( CONNECTION );
        }

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( port ) ) ) {
            httpServer.alwaysSetDate = false;
            httpServer.alwaysSetKeepAlive = false;
            httpServer.start();

            assertGet( "http://localhost:" + port + "/" )
                .hasHeadersSize( 1 )
                .doesNotContainHeader( DATE )
                .doesNotContainHeader( CONNECTION );
        }
    }

    @Test
    public void testBindToSpecificPort() throws IOException {
        int port = Ports.getFreePort( getClass() );
        int testPort = Ports.getFreePort( getClass() );
        int testPort2 = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( port ) ) ) {
            httpServer.handlers.add( new KeepaliveRequestsHandler( 1000 ) );
            httpServer.handlers.add( new CompressionNioHandler() );
            httpServer.handlers.add( new BlockingReadTimeoutHandler( Dates.s( 60 ) ) );

            httpServer.additionalHttpPorts.put( "test", testPort );
            httpServer.additionalHttpPorts.put( "test2", testPort2 );

            httpServer.bind( "/test", exchange -> exchange.responseOk( "test", Http.ContentType.TEXT_PLAIN ), "test" );
            httpServer.bind( "/test2", exchange -> exchange.responseOk( "test2", Http.ContentType.TEXT_PLAIN ), "test2" );

            httpServer.start();
            httpServer.bind( "/test3", exchange -> exchange.responseOk( "test3", Http.ContentType.TEXT_PLAIN ), "test2" );

            assertGet( "http://localhost:" + testPort + "/test" ).body().isEqualTo( "test" );
            assertGet( "http://localhost:" + testPort2 + "/test2" ).body().isEqualTo( "test2" );
            assertGet( "http://localhost:" + testPort2 + "/test3" ).body().isEqualTo( "test3" );
        }
    }

    /**
     * keytool -genkey -alias ssl -keyalg RSA -keysize 2048 -dname "CN=localhost,OU=IT" -keystore master.jks -storepass 1234567 -keypass 1234567
     */
    @Test
    public void testHttps() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        ClientConnector connector = new ClientConnector();

        SslContextFactory.Client sslContextFactory = new SslContextFactory.Client();
        sslContextFactory.setKeyStorePath( Resources.filePath( getClass(), "/oap/http/test_https.jks" ).get() );
        sslContextFactory.setKeyStorePassword( "1234567" );
        connector.setSslContextFactory( sslContextFactory );

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( httpPort, httpsPort, Resources.urlOrThrow( getClass(), "/oap/http/test_https.jks" ), "1234567" ) );
             org.eclipse.jetty.client.HttpClient httpClient = OapHttpClient.customHttpClient().transport( new HttpClientTransportDynamic( connector ) ).build() ) {
            httpClient.start();

            new TestHttpHandler( httpServer, "/test", "default-https" );
            new HealthHttpHandler( httpServer, "/healtz", "default-http" ).start();

            httpServer.start();

            assertGet( httpClient, "https://localhost:" + httpsPort + "/test", Map.of(), Map.of() ).body().isEqualTo( "ok" );
            assertGet( "http://localhost:" + httpPort + "/healtz" ).hasCode( Http.StatusCode.NO_CONTENT );
        }
    }

    @Test
    public void testHttpsSslHandshakePool() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );
        Tags tags = Tags.of( "port", String.valueOf( httpsPort ) );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort );
             org.eclipse.jetty.client.HttpClient httpClient = httpsClient() ) {
            httpServer.sslHandshakeThreads = 2;
            new TestHttpHandler( httpServer, "/test", "default-https" );

            httpServer.start();

            assertGet( httpClient, "https://localhost:" + httpsPort + "/test", Map.of(), Map.of() ).body().isEqualTo( "ok" );

            assertThat( httpServer.sslHandshakeExecutor.getCorePoolSize() ).isEqualTo( 2 );
            assertThat( metrics.get( NioHttpServer.NIO_SSL_HANDSHAKE_COMPLETED, tags ).functionCounter().count() ).isGreaterThan( 0 );
            assertThat( metrics.get( NioHttpServer.NIO_SSL_HANDSHAKE_TASK, tags ).timer().count() ).isGreaterThan( 0 );
            metrics.assertMetric( NioHttpServer.NIO_SSL_HANDSHAKE, tags.and( "type", "queue" ) ).isGauge().isEqualTo( 0 );
            metrics.assertMetric( NioHttpServer.NIO_SSL_HANDSHAKE, tags.and( "type", "active" ) ).isGauge();
            metrics.assertMetric( NioHttpServer.NIO_SSL_HANDSHAKE_REJECTED, tags ).isCounter().isEqualTo( 0 );
        }
    }

    @Test
    public void testHttpsSslHandshakeRejected() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );
        Tags tags = Tags.of( "port", String.valueOf( httpsPort ) );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort );
             org.eclipse.jetty.client.HttpClient httpClient = httpsClient() ) {
            httpServer.sslHandshakeThreads = 1;
            httpServer.sslHandshakeMinThreads = 1;
            httpServer.sslHandshakeQueue = 1;
            new TestHttpHandler( httpServer, "/test", "default-https" );
            new HealthHttpHandler( httpServer, "/healtz", "default-http" ).start();

            httpServer.start();

            CountDownLatch latch = new CountDownLatch( 1 );
            try {
                // the only handshake thread is busy, the queue is full
                httpServer.sslHandshakeExecutor.execute( () -> awaitUninterruptibly( latch ) );
                httpServer.sslHandshakeExecutor.execute( () -> awaitUninterruptibly( latch ) );

                assertThatThrownBy( () -> httpClient.newRequest( "https://localhost:" + httpsPort + "/test" )
                    .timeout( 10, TimeUnit.SECONDS )
                    .send() )
                    .isInstanceOfAny( ExecutionException.class, TimeoutException.class );
                assertThat( metrics.get( NioHttpServer.NIO_SSL_HANDSHAKE_REJECTED, tags ).counter().count() ).isGreaterThan( 0 );

                // io threads are free
                assertGet( "http://localhost:" + httpPort + "/healtz" ).hasCode( Http.StatusCode.NO_CONTENT );
            } finally {
                latch.countDown();
            }

            assertGet( httpClient, "https://localhost:" + httpsPort + "/test", Map.of(), Map.of() ).body().isEqualTo( "ok" );
        }
    }

    @Test
    public void testHttpsSslHandshakeInline() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort );
             org.eclipse.jetty.client.HttpClient httpClient = httpsClient() ) {
            httpServer.sslHandshakeOffload = false;
            new TestHttpHandler( httpServer, "/test", "default-https" );

            httpServer.start();

            assertGet( httpClient, "https://localhost:" + httpsPort + "/test", Map.of(), Map.of() ).body().isEqualTo( "ok" );
            assertThat( httpServer.sslHandshakeExecutor ).isNull();
        }
    }

    @Test
    public void testHttpsSslHandshakeThreadsRelativeToCores() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslHandshakeThreads = -1;

            httpServer.start();

            assertThat( httpServer.sslHandshakeExecutor.getCorePoolSize() )
                .isEqualTo( Math.max( 2, Runtime.getRuntime().availableProcessors() - 1 ) );
        }
    }

    @Test
    public void testHttpsSslHandshakeMinThreads() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslHandshakeThreads = 1;

            httpServer.start();

            assertThat( httpServer.sslHandshakeExecutor.getCorePoolSize() ).isEqualTo( 2 );
        }
    }

    @Test
    public void testHttpsSslHandshakeOffloadRuntime() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );
        Tags tags = Tags.of( "port", String.valueOf( httpsPort ) );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslHandshakeOffload = false;
            new TestHttpHandler( httpServer, "/test", "default-https" );

            httpServer.start();

            assertHttpsOk( httpsPort );
            assertThat( httpServer.sslHandshakeExecutor ).isNull();

            httpServer.setSslHandshakeOffload( true );

            ThreadPoolExecutor executor = httpServer.sslHandshakeExecutor;
            assertThat( executor ).isNotNull();
            assertHttpsOk( httpsPort );
            double completed = metrics.get( NioHttpServer.NIO_SSL_HANDSHAKE_COMPLETED, tags ).functionCounter().count();
            assertThat( completed ).isGreaterThan( 0 );

            httpServer.setSslHandshakeOffload( false );

            assertThat( httpServer.sslHandshakeExecutor ).isNull();
            assertThat( executor.isShutdown() ).isTrue();
            assertHttpsOk( httpsPort );
            assertThat( metrics.get( NioHttpServer.NIO_SSL_HANDSHAKE_COMPLETED, tags ).functionCounter().count() )
                .isGreaterThanOrEqualTo( completed );
        }
    }

    @Test
    public void testHttpsSslHandshakeThreadsRuntime() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslHandshakeThreads = 2;
            new TestHttpHandler( httpServer, "/test", "default-https" );

            httpServer.start();

            ThreadPoolExecutor executor = httpServer.sslHandshakeExecutor;
            assertThat( executor.getCorePoolSize() ).isEqualTo( 2 );

            httpServer.setSslHandshakeThreads( 3 );
            assertThat( httpServer.sslHandshakeExecutor ).isSameAs( executor );
            assertThat( executor.getCorePoolSize() ).isEqualTo( 3 );
            assertThat( executor.getMaximumPoolSize() ).isEqualTo( 3 );

            httpServer.setSslHandshakeMinThreads( 4 );
            assertThat( executor.getCorePoolSize() ).isEqualTo( 4 );
            assertThat( executor.getMaximumPoolSize() ).isEqualTo( 4 );

            httpServer.setSslHandshakeMinThreads( 1 );
            httpServer.setSslHandshakeThreads( 1 );
            assertThat( httpServer.sslHandshakeExecutor ).isSameAs( executor );
            assertThat( executor.getCorePoolSize() ).isEqualTo( 1 );
            assertThat( executor.getMaximumPoolSize() ).isEqualTo( 1 );

            assertHttpsOk( httpsPort );
        }
    }

    @Test
    public void testHttpsSslHandshakeQueueRuntime() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );
        Tags tags = Tags.of( "port", String.valueOf( httpsPort ) );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslHandshakeQueue = 1;
            new TestHttpHandler( httpServer, "/test", "default-https" );

            httpServer.start();

            ThreadPoolExecutor executor = httpServer.sslHandshakeExecutor;
            assertThat( executor.getQueue().remainingCapacity() ).isEqualTo( 1 );

            httpServer.setSslHandshakeQueue( 8 );

            assertThat( httpServer.sslHandshakeExecutor ).isNotSameAs( executor );
            assertThat( httpServer.sslHandshakeExecutor.getQueue().remainingCapacity() ).isEqualTo( 8 );
            assertThat( executor.isShutdown() ).isTrue();

            assertHttpsOk( httpsPort );
            metrics.assertMetric( NioHttpServer.NIO_SSL_HANDSHAKE_REJECTED, tags ).isCounter().isEqualTo( 0 );
        }
    }

    @Test
    public void testHttpsSslHandshakeSetterBeforeStart() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.setSslHandshakeThreads( 3 );
            httpServer.setSslHandshakeOffload( true );
            assertThat( httpServer.sslHandshakeExecutor ).isNull();

            httpServer.start();

            assertThat( httpServer.sslHandshakeExecutor.getCorePoolSize() ).isEqualTo( 3 );
        }
    }

    @Test
    public void testConnectionsOpened() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );
        Tags httpTags = Tags.of( "port", String.valueOf( httpPort ) );
        Tags httpsTags = Tags.of( "port", String.valueOf( httpsPort ) );

        List<Socket> sockets = new ArrayList<>();

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            new TestHttpHandler( httpServer, "/test", "default-https" );
            new HealthHttpHandler( httpServer, "/healtz", "default-http" ).start();

            httpServer.start();

            metrics.assertMetric( NioHttpServer.NIO_CONNECTIONS_OPENED, httpTags ).isCounter().isEqualTo( 0 );
            metrics.assertMetric( NioHttpServer.NIO_CONNECTIONS_OPENED, httpsTags ).isCounter().isEqualTo( 0 );

            // connections without requests / TLS handshake are counted at accept
            for( int i = 0; i < 3; i++ ) sockets.add( new Socket( "localhost", httpPort ) );
            sockets.add( new Socket( "localhost", httpsPort ) );

            assertEventually( 100, 100, () -> {
                metrics.assertMetric( NioHttpServer.NIO_CONNECTIONS_OPENED, httpTags ).isCounter().isEqualTo( 3 );
                metrics.assertMetric( NioHttpServer.NIO_CONNECTIONS_OPENED, httpsTags ).isCounter().isEqualTo( 1 );
            } );

            assertGet( "http://localhost:" + httpPort + "/healtz" ).hasCode( Http.StatusCode.NO_CONTENT );
            assertHttpsOk( httpsPort );

            assertThat( metrics.get( NioHttpServer.NIO_CONNECTIONS_OPENED, httpTags ).counter().count() ).isGreaterThan( 3 );
            assertThat( metrics.get( NioHttpServer.NIO_CONNECTIONS_OPENED, httpsTags ).counter().count() ).isGreaterThan( 1 );
        } finally {
            for( Socket socket : sockets ) socket.close();
        }
    }

    @Test
    public void testTlsDefaults() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.start();

            SSLSession tls13 = tlsHandshake( httpsPort, null, null, null );
            assertThat( tls13.getProtocol() ).isEqualTo( "TLSv1.3" );
            assertThat( tls13.getCipherSuite() ).isEqualTo( "TLS_AES_128_GCM_SHA256" );

            SSLSession tls12 = tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, null, null );
            assertThat( tls12.getProtocol() ).isEqualTo( "TLSv1.2" );
            assertThat( tls12.getCipherSuite() ).isEqualTo( "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256" );

            // the post-quantum hybrid is disabled by default
            assertThatThrownBy( () -> tlsHandshake( httpsPort, TLS13, null, new String[] { "X25519MLKEM768" } ) )
                .isInstanceOf( SSLException.class );
        }
    }

    @Test
    public void testTlsRuntime() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            new TestHttpHandler( httpServer, "/test", "default-https" );
            httpServer.start();

            httpServer.setSslProtocols( List.of( "TLSv1.3" ) );
            assertThatThrownBy( () -> tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, null, null ) )
                .isInstanceOf( SSLException.class );
            assertThat( tlsHandshake( httpsPort, null, null, null ).getProtocol() ).isEqualTo( "TLSv1.3" );
            assertHttpsOk( httpsPort );

            httpServer.setSslNamedGroups( List.of( "X25519MLKEM768", "x25519" ) );
            assertThat( tlsHandshake( httpsPort, TLS13, null, new String[] { "X25519MLKEM768" } ).getProtocol() ).isEqualTo( "TLSv1.3" );

            httpServer.setSslCipherSuites( List.of( "TLS_CHACHA20_POLY1305_SHA256" ) );
            assertThat( tlsHandshake( httpsPort, null, null, null ).getCipherSuite() ).isEqualTo( "TLS_CHACHA20_POLY1305_SHA256" );

            assertThatThrownBy( () -> httpServer.setSslCipherSuites( List.of( "BOGUS" ) ) )
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessageContaining( "BOGUS" );
            assertThatThrownBy( () -> httpServer.setSslNamedGroups( List.of( "bogus-group" ) ) )
                .isInstanceOf( IllegalArgumentException.class );
            assertThat( httpServer.sslCipherSuites ).containsExactly( "TLS_CHACHA20_POLY1305_SHA256" );
            assertThat( tlsHandshake( httpsPort, null, null, null ).getCipherSuite() ).isEqualTo( "TLS_CHACHA20_POLY1305_SHA256" );
        }
    }

    @Test
    public void testTlsValidation() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.start();

            // JSSE names are case-sensitive: 'tlsv1.3' would break every new connection
            assertThatThrownBy( () -> httpServer.setSslProtocols( List.of( "tlsv1.3" ) ) ).isInstanceOf( IllegalArgumentException.class );
            assertThatThrownBy( () -> httpServer.setSslCipherSuites( List.of( "tls_aes_128_gcm_sha256" ) ) ).isInstanceOf( IllegalArgumentException.class );
            // named groups are case-insensitive in JSSE
            httpServer.setSslNamedGroups( List.of( "X25519", "secp256r1" ) );

            // supported, but disabled by jdk.tls.disabledAlgorithms
            assertThatThrownBy( () -> httpServer.setSslProtocols( List.of( "TLSv1.1" ) ) ).isInstanceOf( IllegalArgumentException.class );
            assertThatThrownBy( () -> httpServer.setSslCipherSuites( List.of( "TLS_RSA_WITH_AES_128_GCM_SHA256" ) ) ).isInstanceOf( IllegalArgumentException.class );

            // no cipher suite for the protocol
            httpServer.setSslCipherSuites( List.of( "TLS_CHACHA20_POLY1305_SHA256" ) );
            assertThatThrownBy( () -> httpServer.setSslProtocols( List.of( "TLSv1.2" ) ) )
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessageContaining( "no cipher suite" );
            assertThat( httpServer.sslProtocols ).containsExactly( "TLSv1.3", "TLSv1.2" );

            // the setter keeps a copy
            List<String> cipherSuites = new ArrayList<>( List.of( "TLS_AES_128_GCM_SHA256" ) );
            httpServer.setSslCipherSuites( cipherSuites );
            cipherSuites.add( "BOGUS" );
            assertThat( httpServer.sslCipherSuites ).containsExactly( "TLS_AES_128_GCM_SHA256" );

            assertThat( tlsHandshake( httpsPort, null, null, null ).getCipherSuite() ).isEqualTo( "TLS_AES_128_GCM_SHA256" );
        }
    }

    @Test
    public void testTlsInvalidSettingsFailStart() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslNamedGroups = List.of( "bogus-group" );

            assertThatThrownBy( httpServer::start ).isInstanceOf( IllegalArgumentException.class );
            assertThat( httpServer.undertow ).isNull();
        }
    }

    @Test
    public void testTlsLegacyCbcClient() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.start();

            SSLSession session = tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, new String[] { "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256" }, null );
            assertThat( session.getCipherSuite() ).isEqualTo( "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256" );
        }
    }

    /**
     * TLSv1.2 picks an ECDSA certificate only if its curve is an enabled named group.
     * keytool -genkeypair -alias ec521 -keyalg EC -groupname secp521r1 -sigalg SHA512withECDSA -dname "CN=localhost,OU=IT" -validity 36500 -keystore test_https_p521.jks -storetype JKS -storepass 1234567 -keypass 1234567
     */
    @Test
    public void testTlsP521Certificate() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( httpPort, httpsPort,
            Resources.urlOrThrow( getClass(), "/oap/http/test_https_p521.jks" ), "1234567" ) ) ) {
            httpServer.start();

            assertThat( peerKeyAlgorithm( tlsHandshake( httpsPort, null, null, null ) ) ).isEqualTo( "EC" );
            SSLSession tls12 = tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, null, null );
            assertThat( tls12.getCipherSuite() ).isEqualTo( "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256" );
        }
    }

    /**
     * test_https_dual.jks: RSA + EC entries
     * keytool -genkeypair -alias rsa -keyalg RSA -keysize 2048 -sigalg SHA256withRSA -dname "CN=localhost,OU=IT" -validity 36500 -keystore test_https_dual.jks -storetype JKS -storepass 1234567 -keypass 1234567
     * keytool -genkeypair -alias ec -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -dname "CN=localhost,OU=IT" -validity 36500 -keystore test_https_dual.jks -storetype JKS -storepass 1234567 -keypass 1234567
     */
    @Test
    public void testTlsEcdsaCertificate() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( httpPort, httpsPort,
            Resources.urlOrThrow( getClass(), "/oap/http/test_https_dual.jks" ), "1234567" ) ) ) {
            httpServer.start();

            SSLSession tls13 = tlsHandshake( httpsPort, null, null, null );
            assertThat( peerKeyAlgorithm( tls13 ) ).isEqualTo( "EC" );
            assertThat( tls13.getCipherSuite() ).isEqualTo( "TLS_AES_128_GCM_SHA256" );

            SSLSession tls12 = tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, null, null );
            assertThat( peerKeyAlgorithm( tls12 ) ).isEqualTo( "EC" );
            assertThat( tls12.getCipherSuite() ).isEqualTo( "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256" );

            // a client without ECDSA: the RSA certificate
            SSLSession rsaOnly = tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, new String[] { "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256" }, null );
            assertThat( peerKeyAlgorithm( rsaOnly ) ).isEqualTo( "RSA" );
        }
    }

    @Test
    public void testRefreshCertificatesKeepsSslContextIfUnchanged() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );
        Path keyStore = Files.createTempFile( "nio-http-server", ".jks" );

        try {
            Files.copy( Resources.filePath( getClass(), "/oap/http/test_https.jks" ).get(), keyStore, StandardCopyOption.REPLACE_EXISTING );

            try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( httpPort, httpsPort, keyStore.toUri().toURL(), "1234567" ) ) ) {
                httpServer.autoRefreshCertificates = -1;
                httpServer.start();

                SSLContext sslContext = httpsSslContext( httpServer );
                assertThat( peerKeyAlgorithm( tlsHandshake( httpsPort, null, null, null ) ) ).isEqualTo( "RSA" );

                httpServer.refreshCertificates();
                assertThat( httpsSslContext( httpServer ) ).isSameAs( sslContext );

                Files.copy( Resources.filePath( getClass(), "/oap/http/test_https_dual.jks" ).get(), keyStore, StandardCopyOption.REPLACE_EXISTING );
                httpServer.refreshCertificates();
                assertThat( httpsSslContext( httpServer ) ).isNotSameAs( sslContext );

                SSLSession session = tlsHandshake( httpsPort, null, null, null );
                assertThat( peerKeyAlgorithm( session ) ).isEqualTo( "EC" );
                assertThat( session.getCipherSuite() ).isEqualTo( "TLS_AES_128_GCM_SHA256" );
            }
        } finally {
            Files.deleteIfExists( keyStore );
        }
    }

    @Test
    public void testSslConnections() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.start();

            // a connection without a TLS handshake is not counted
            try( Socket ignored = new Socket( "localhost", httpsPort ) ) {
                assertEventually( 100, 100, () -> metrics.assertMetric( NioHttpServer.NIO_CONNECTIONS_OPENED, Tags.of( "port", String.valueOf( httpsPort ) ) )
                    .isCounter().isEqualTo( 1 ) );
            }
            assertThat( sslConnections( httpsPort ) ).isEqualTo( 0 );

            // TLSv1.3: ServerHello key_share
            tlsHandshake( httpsPort, null, null, null );
            assertEventually( 100, 100, () -> metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS,
                sslConnectionTags( httpsPort, "TLSv1.3", "TLS_AES_128_GCM_SHA256", "x25519", "RSA", false ) ).isCounter().isEqualTo( 1 ) );

            // TLSv1.2: ServerKeyExchange named_curve
            tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, null, new String[] { "secp384r1" } );
            assertEventually( 100, 100, () -> metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS,
                sslConnectionTags( httpsPort, "TLSv1.2", "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256", "secp384r1", "RSA", false ) ).isCounter().isEqualTo( 1 ) );

            // HelloRetryRequest: the client key share ( x25519 ) is not enabled on the server
            httpServer.setSslNamedGroups( List.of( "secp384r1" ) );
            tlsHandshake( httpsPort, TLS13, null, new String[] { "x25519", "secp384r1" } );
            assertEventually( 100, 100, () -> metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS,
                sslConnectionTags( httpsPort, "TLSv1.3", "TLS_AES_128_GCM_SHA256", "secp384r1", "RSA", false ) ).isCounter().isEqualTo( 1 ) );

            // the post-quantum hybrid
            httpServer.setSslNamedGroups( List.of( "X25519MLKEM768", "x25519" ) );
            tlsHandshake( httpsPort, TLS13, null, new String[] { "X25519MLKEM768" } );
            assertEventually( 100, 100, () -> metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS,
                sslConnectionTags( httpsPort, "TLSv1.3", "TLS_AES_128_GCM_SHA256", "X25519MLKEM768", "RSA", false ) ).isCounter().isEqualTo( 1 ) );

            assertThat( sslConnections( httpsPort ) ).isEqualTo( 4 );
        }
    }

    @Test
    public void testSslConnectionsEcCertificate() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = new NioHttpServer( new NioHttpServer.DefaultPort( httpPort, httpsPort,
            Resources.urlOrThrow( getClass(), "/oap/http/test_https_dual.jks" ), "1234567" ) ) ) {
            httpServer.start();

            tlsHandshake( httpsPort, null, null, null );
            tlsHandshake( httpsPort, new String[] { "TLSv1.2" }, new String[] { "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256" }, null );

            assertEventually( 100, 100, () -> {
                metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS, sslConnectionTags( httpsPort, "TLSv1.3", "TLS_AES_128_GCM_SHA256", "x25519", "EC", false ) )
                    .isCounter().isEqualTo( 1 );
                metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS,
                    sslConnectionTags( httpsPort, "TLSv1.2", "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256", "x25519", "RSA", false ) ).isCounter().isEqualTo( 1 );
            } );
        }
    }

    /**
     * xnio sets the server session timeout to 0 unless configured: the session tickets go with lifetime 0, the clients discard them
     */
    @Test
    public void testSslSessionResumption() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            new TestHttpHandler( httpServer, "/test", "default-https" );
            httpServer.start();

            String cipher12 = "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256";
            SSLContext client12 = trustAllSslContext();
            assertThat( tlsRequest( client12, httpsPort, "TLSv1.2" ) ).endsWith( "ok" );
            assertThat( tlsRequest( client12, httpsPort, "TLSv1.2" ) ).endsWith( "ok" );
            assertEventually( 100, 100, () -> {
                metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS, sslConnectionTags( httpsPort, "TLSv1.2", cipher12, "x25519", "RSA", false ) )
                    .isCounter().isEqualTo( 1 );
                // the abbreviated handshake: no key exchange
                metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS, sslConnectionTags( httpsPort, "TLSv1.2", cipher12, "none", "RSA", true ) )
                    .isCounter().isEqualTo( 1 );
            } );

            // TLSv1.3: the ticket is a post-handshake message, the client reads it with the response
            SSLContext client13 = trustAllSslContext();
            assertThat( tlsRequest( client13, httpsPort, "TLSv1.3" ) ).endsWith( "ok" );
            assertThat( tlsRequest( client13, httpsPort, "TLSv1.3" ) ).endsWith( "ok" );
            assertEventually( 100, 100, () -> {
                metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS, sslConnectionTags( httpsPort, "TLSv1.3", "TLS_AES_128_GCM_SHA256", "x25519", "RSA", false ) )
                    .isCounter().isEqualTo( 1 );
                // psk_dhe_ke: the key exchange is still there
                metrics.assertMetric( NioHttpServer.NIO_SSL_CONNECTIONS, sslConnectionTags( httpsPort, "TLSv1.3", "TLS_AES_128_GCM_SHA256", "x25519", "RSA", true ) )
                    .isCounter().isEqualTo( 1 );
            } );
        }
    }

    @Test
    public void testSslSessionTimeout() throws Exception {
        int httpPort = Ports.getFreePort( getClass() );
        int httpsPort = Ports.getFreePort( getClass() );

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.start();

            assertThat( httpsSslContext( httpServer ).getServerSessionContext().getSessionTimeout() ).isEqualTo( 86400 );
            assertThat( httpsSslContext( httpServer ).getServerSessionContext().getSessionCacheSize() ).isEqualTo( 20480 );

            httpServer.setSslSessionTimeout( 3600 );
            httpServer.setSslSessionCacheSize( 100 );
            assertThat( httpsSslContext( httpServer ).getServerSessionContext().getSessionTimeout() ).isEqualTo( 3600 );
            assertThat( httpsSslContext( httpServer ).getServerSessionContext().getSessionCacheSize() ).isEqualTo( 100 );

            assertThatThrownBy( () -> httpServer.setSslSessionTimeout( 0 ) ).isInstanceOf( IllegalArgumentException.class );
            assertThatThrownBy( () -> httpServer.setSslSessionTimeout( 604801 ) ).isInstanceOf( IllegalArgumentException.class );
            assertThatThrownBy( () -> httpServer.setSslSessionCacheSize( -1 ) ).isInstanceOf( IllegalArgumentException.class );
            assertThat( httpServer.sslSessionTimeout ).isEqualTo( 3600 );
            assertThat( httpsSslContext( httpServer ).getServerSessionContext().getSessionTimeout() ).isEqualTo( 3600 );
        }

        try( NioHttpServer httpServer = httpsServer( httpPort, httpsPort ) ) {
            httpServer.sslSessionTimeout = 0;
            assertThatThrownBy( httpServer::start ).isInstanceOf( IllegalArgumentException.class );
        }
    }

    private static Tags sslConnectionTags( int port, String protocol, String cipher, String group, String cert, boolean resumed ) {
        return Tags.of( "port", String.valueOf( port ), "protocol", protocol, "cipher", cipher, "group", group, "cert", cert,
            "resumed", String.valueOf( resumed ) );
    }

    private static SSLContext trustAllSslContext() throws Exception {
        SSLContext sslContext = SSLContext.getInstance( "TLS" );
        sslContext.init( null, new TrustManager[] { new TrustAllManager() }, null );
        return sslContext;
    }

    /**
     * GET /test over a new connection, the response is read to the end ( the TLSv1.3 NewSessionTicket is processed )
     */
    private static String tlsRequest( SSLContext sslContext, int port, String protocol ) throws Exception {
        try( SSLSocket socket = ( SSLSocket ) sslContext.getSocketFactory().createSocket( "localhost", port ) ) {
            socket.setSoTimeout( 10_000 );
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setProtocols( new String[] { protocol } );
            socket.setSSLParameters( parameters );
            socket.getOutputStream().write( "GET /test HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".getBytes( StandardCharsets.US_ASCII ) );
            socket.getOutputStream().flush();
            return new String( socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII );
        }
    }

    private static double sslConnections( int port ) {
        return Metrics.globalRegistry.find( NioHttpServer.NIO_SSL_CONNECTIONS ).tag( "port", String.valueOf( port ) )
            .counters().stream().mapToDouble( Counter::count ).sum();
    }

    private static SSLContext httpsSslContext( NioHttpServer httpServer ) {
        return httpServer.undertow.getListenerInfo().stream()
            .filter( li -> li.getSslContext() != null )
            .findFirst()
            .orElseThrow()
            .getSslContext();
    }

    private static String peerKeyAlgorithm( SSLSession session ) throws SSLPeerUnverifiedException {
        return session.getPeerCertificates()[0].getPublicKey().getAlgorithm();
    }

    /**
     * a new SSLContext per call: a full handshake, no resumption
     */
    private static SSLSession tlsHandshake( int port, String[] protocols, String[] cipherSuites, String[] namedGroups ) throws Exception {
        SSLContext sslContext = SSLContext.getInstance( "TLS" );
        sslContext.init( null, new TrustManager[] { new TrustAllManager() }, null );

        try( SSLSocket socket = ( SSLSocket ) sslContext.getSocketFactory().createSocket( "localhost", port ) ) {
            socket.setSoTimeout( 10_000 );
            SSLParameters parameters = socket.getSSLParameters();
            if( protocols != null ) parameters.setProtocols( protocols );
            if( cipherSuites != null ) parameters.setCipherSuites( cipherSuites );
            if( namedGroups != null ) parameters.setNamedGroups( namedGroups );
            socket.setSSLParameters( parameters );
            socket.startHandshake();
            return socket.getSession();
        }
    }

    private void assertHttpsOk( int httpsPort ) throws Exception {
        // a new client - a new TLS handshake
        try( org.eclipse.jetty.client.HttpClient httpClient = httpsClient() ) {
            assertGet( httpClient, "https://localhost:" + httpsPort + "/test", Map.of(), Map.of() ).body().isEqualTo( "ok" );
        }
    }

    private NioHttpServer httpsServer( int httpPort, int httpsPort ) {
        return new NioHttpServer( new NioHttpServer.DefaultPort( httpPort, httpsPort, Resources.urlOrThrow( getClass(), "/oap/http/test_https.jks" ), "1234567" ) );
    }

    private org.eclipse.jetty.client.HttpClient httpsClient() throws Exception {
        ClientConnector connector = new ClientConnector();

        SslContextFactory.Client sslContextFactory = new SslContextFactory.Client();
        sslContextFactory.setKeyStorePath( Resources.filePath( getClass(), "/oap/http/test_https.jks" ).get() );
        sslContextFactory.setKeyStorePassword( "1234567" );
        connector.setSslContextFactory( sslContextFactory );

        org.eclipse.jetty.client.HttpClient httpClient = OapHttpClient.customHttpClient().transport( new HttpClientTransportDynamic( connector ) ).build();
        httpClient.start();
        return httpClient;
    }

    private static void awaitUninterruptibly( CountDownLatch latch ) {
        try {
            latch.await();
        } catch( InterruptedException e ) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class TrustAllManager implements X509TrustManager {
        @Override
        public void checkClientTrusted( X509Certificate[] chain, String authType ) {
        }

        @Override
        public void checkServerTrusted( X509Certificate[] chain, String authType ) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }

    public static class TestHttpHandler implements HttpHandler {
        public TestHttpHandler( NioHttpServer server, String prefix, String port ) {
            server.bind( prefix, this, port );
        }

        @Override
        public void handleRequest( HttpServerExchange exchange ) {
            assertThat( Thread.currentThread().isVirtual() ).isTrue();

            exchange.responseOk( "ok", Http.ContentType.TEXT_PLAIN );
        }
    }
}
