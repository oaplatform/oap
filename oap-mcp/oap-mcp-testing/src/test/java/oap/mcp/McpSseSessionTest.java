/*
 *
 *  * Copyright (c) Xenoss
 *  * Unauthorized copying of this file, via any medium is strictly prohibited
 *  * Proprietary and confidential
 *
 *
 */

package oap.mcp;

import org.testng.annotations.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static oap.testng.Asserts.assertEventually;
import static org.assertj.core.api.Assertions.assertThat;

public class McpSseSessionTest extends AbstractMcpTest {
    private static McpService mcpService() {
        return kernel.service( "oap-mcp", "mcp-service" );
    }

    private static void assertSessionClosed( String sessionId ) {
        assertEventually( Duration.ofSeconds( 10 ), Duration.ofMillis( 50 ),
            () -> assertThat( mcpService().getSession( sessionId ) ).isNull() );
    }

    @Test
    public void clientDisconnect() throws IOException {
        String sessionId;
        try( SseConnection connection = new SseConnection() ) {
            sessionId = connection.sessionId;
            assertThat( mcpService().getSession( sessionId ) ).isNotNull();
        }

        assertSessionClosed( sessionId );
    }

    @Test
    public void closeSession() throws IOException {
        try( SseConnection connection = new SseConnection() ) {
            mcpService().closeSession( connection.sessionId );

            assertThat( mcpService().getSession( connection.sessionId ) ).isNull();
            connection.awaitEndOfStream();
        }
    }

    @Test
    public void heartbeatKeepsSession() throws Exception {
        try( SseConnection connection = new SseConnection(); var client = createClient() ) {
            for( int i = 0; i < 5; i++ ) connection.awaitLine( ": ping" );

            assertThat( mcpService().getSession( connection.sessionId ) ).isNotNull();
            assertThat( client.listTools().tools() ).isNotEmpty();
        }
    }

    private static class SseConnection implements AutoCloseable {
        private static final String SESSION_ID = "sessionId=";

        final String sessionId;
        private final Socket socket;
        private final BufferedReader reader;

        SseConnection() throws IOException {
            URI uri = URI.create( kernel.httpUrl( "/mcp/sse" ) );
            socket = new Socket( uri.getHost(), uri.getPort() );
            socket.setSoTimeout( 10_000 );
            socket.getOutputStream().write( ( "GET " + uri.getPath() + " HTTP/1.1\r\n"
                + "Host: " + uri.getAuthority() + "\r\n"
                + "X-Access-Token: " + TestUserProvider.ACCESS_KEY + "\r\n"
                + "X-API-Key: " + TestUserProvider.API_KEY + "\r\n\r\n" ).getBytes( UTF_8 ) );
            socket.getOutputStream().flush();
            reader = new BufferedReader( new InputStreamReader( socket.getInputStream(), UTF_8 ) );

            String endpoint = awaitLine( SESSION_ID );
            sessionId = endpoint.substring( endpoint.indexOf( SESSION_ID ) + SESSION_ID.length() );
        }

        String awaitLine( String text ) throws IOException {
            String line = reader.readLine();
            while( line != null && !line.contains( text ) ) line = reader.readLine();
            assertThat( line ).as( "line with '%s'", text ).isNotNull();
            return line;
        }

        /**
         * the connection is keep-alive: the end of the response is the last ( empty ) chunk, not EOF
         */
        void awaitEndOfStream() throws IOException {
            String line = reader.readLine();
            while( line != null && !"0".equals( line ) ) line = reader.readLine();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
