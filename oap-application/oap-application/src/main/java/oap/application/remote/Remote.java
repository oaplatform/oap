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
package oap.application.remote;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import lombok.extern.slf4j.Slf4j;
import oap.http.server.nio.HttpHandler;
import oap.http.server.nio.HttpServerExchange;
import oap.http.server.nio.NioHttpServer;
import org.apache.commons.lang3.mutable.MutableInt;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static java.net.HttpURLConnection.HTTP_BAD_REQUEST;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;
import static java.net.HttpURLConnection.HTTP_OK;
import static java.net.HttpURLConnection.HTTP_UNSUPPORTED_TYPE;
import static oap.http.Http.ContentType.TEXT_PLAIN;
import static oap.http.Http.Headers.CONTENT_TYPE;


@Slf4j
public class Remote implements HttpHandler {
    private final Counter errorMetrics;
    private final Counter successMetrics;

    private final String context;
    private final RemoteServices services;

    public Remote( String context, RemoteServices services, NioHttpServer server ) {
        this( context, services, server, null );
    }

    public Remote( String context, RemoteServices services, NioHttpServer server, String port ) {
        this.context = context;
        this.services = services;

        log.debug( "Initializing remote for {}...", services.getName() );

        if( port != null ) {
            server.bind( context, this, port );
        } else {
            server.bind( context, this );
        }

        errorMetrics = Metrics.counter( "remote_server", Tags.of( "status", "error" ) );
        successMetrics = Metrics.counter( "remote_server", Tags.of( "status", "success" ) );
    }

    public void start() {
        log.info( "context {} codecs {}", context, RemoteCodecs.all().stream().map( RemoteCodec::name ).toList() );
    }

    @Override
    public String toString() {
        return getClass().getName();
    }

    @Override
    public void handleRequest( HttpServerExchange exchange ) {
        String contentType = exchange.getRequestHeader( CONTENT_TYPE );
        RemoteCodec codec = RemoteCodecs.byContentType( contentType ).orElse( null );
        if( codec == null ) {
            errorMetrics.increment();
            sendText( exchange, HTTP_UNSUPPORTED_TYPE, "unsupported remote content type '" + contentType + "', available "
                + RemoteCodecs.all().stream().map( RemoteCodec::contentType ).toList() );
            return;
        }

        RemoteRequest request = null;
        try {
            try {
                request = codec.readRequest( exchange.getInputStream() );
            } catch( IOException | RuntimeException e ) {
                log.debug( "invalid {} request", codec.name(), e );
                errorMetrics.increment();
                sendText( exchange, HTTP_BAD_REQUEST, "invalid " + codec.name() + " request: " + e.getMessage() );
                return;
            }

            Object service = services.get( request.service() );

            if( service == null ) {
                errorMetrics.increment();
                String message = request.service() + " not found among " + services.keySet() + " in " + services.getName();
                if( codec == RemoteCodecs.JAVA ) {
                    exchange.setStatusCode( HTTP_NOT_FOUND );
                    exchange.setResponseHeader( CONTENT_TYPE, TEXT_PLAIN );
                    exchange.setReasonPhrase( message );
                } else {
                    writeResponse( exchange, codec, request, HTTP_NOT_FOUND, null, new RemoteInvocationException( message ) );
                }
                return;
            }
            CompletableFuture<?> result;
            MutableInt status = new MutableInt( HTTP_OK );
            try {
                Method method = request.resolve( service.getClass() );
                Object[] arguments;
                try {
                    arguments = request.arguments( method );
                } catch( IOException | RuntimeException e ) {
                    log.debug( "invalid {} request arguments {}", codec.name(), request, e );
                    errorMetrics.increment();
                    sendText( exchange, HTTP_BAD_REQUEST, "invalid " + codec.name() + " request arguments: " + e.getMessage() );
                    return;
                }

                Object invokeResult = method.invoke( service, arguments );

                if( invokeResult instanceof CompletableFuture<?> cf ) {
                    result = cf;
                } else {
                    result = CompletableFuture.completedFuture( invokeResult );
                }

            } catch( NoSuchMethodException | IllegalAccessException e ) {
                // transport error - illegal setup
                // wrapping into RIE to be handled at client's properly
                log.error( "method [{}#{}] doesn't exist or access isn't allowed",
                    service.getClass().getCanonicalName(), request.method(), e );
                log.debug( "request {}", request );
                status.setValue( HTTP_NOT_FOUND );
                result = CompletableFuture.failedFuture( new RemoteInvocationException( e ) );
            } catch( InvocationTargetException e ) {
                // application error
                result = CompletableFuture.failedFuture( e.getCause() );
                log.warn( "{} occurred on call to method [{}#{}]",
                    e.getCause().getClass().getCanonicalName(), service.getClass().getCanonicalName(), request.method(), e );
                log.debug( "request {}", request );
            }

            // the handler runs on a virtual thread (BlockingHandler) and the exchange ends when it returns:
            // wait for the result here, a write from a completion callback would go to an already finished exchange
            Object value = null;
            Throwable error = null;
            try {
                value = result.get();
            } catch( ExecutionException e ) {
                error = e.getCause() instanceof CompletionException ce && ce.getCause() != null ? ce.getCause() : e.getCause();
            } catch( InterruptedException e ) {
                Thread.currentThread().interrupt();
                error = e;
            }

            boolean written = writeResponse( exchange, codec, request, status.getValue(), value, error );

            if( error == null && written ) {
                successMetrics.increment();
            } else {
                errorMetrics.increment();
            }

        } catch( Throwable e ) {
            log.error( "invocation {}", request, e );
        }
    }

    /**
     * @return {@code true} if a successful response was written
     */
    private static boolean writeResponse( HttpServerExchange exchange, RemoteCodec codec, RemoteRequest request, int status, Object value, Throwable error ) {
        exchange.setStatusCode( status );
        exchange.setResponseHeader( CONTENT_TYPE, codec.contentType() );

        try( OutputStream outputStream = exchange.getOutputStream();
             BufferedOutputStream bos = new BufferedOutputStream( outputStream ) ) {
            return codec.writeResponse( bos, value, error );
        } catch( Throwable e ) {
            log.error( "invocation {}", request, e );
            return false;
        }
    }

    private static void sendText( HttpServerExchange exchange, int status, String message ) {
        exchange.setStatusCode( status );
        exchange.setResponseHeader( CONTENT_TYPE, TEXT_PLAIN );
        exchange.send( message );
    }

    /**
     * Java protocol only, see {@link JavaRemoteCodec#readInvocation(InputStream)}.
     */
    public RemoteInvocation getRemoteInvocation( InputStream body ) throws IOException {
        return ( ( JavaRemoteCodec ) RemoteCodecs.JAVA ).readInvocation( body );
    }
}
