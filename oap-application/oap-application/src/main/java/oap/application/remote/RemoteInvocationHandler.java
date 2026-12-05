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

import com.google.common.base.Preconditions;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import lombok.extern.slf4j.Slf4j;
import oap.application.ServiceKernelCommand;
import oap.application.module.Reference;
import oap.http.client.OapHttpClient;
import oap.util.Result;
import org.eclipse.jetty.client.BytesRequestContent;
import org.eclipse.jetty.client.InputStreamResponseListener;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.Response;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import static java.net.HttpURLConnection.HTTP_NOT_FOUND;
import static java.net.HttpURLConnection.HTTP_OK;

@Slf4j
public final class RemoteInvocationHandler implements InvocationHandler {
    private final Counter timeoutMetrics;
    private final Counter errorMetrics;
    private final Counter successMetrics;
    private final String source;
    private final URI uri;
    private final String service;
    private final long timeout;
    private final RemoteCodec codec;

    private RemoteInvocationHandler( String source,
                                     URI uri,
                                     String service,
                                     long timeout,
                                     RemoteCodec codec ) {
        this.source = source;
        this.uri = uri;
        this.service = service;
        this.timeout = timeout;
        this.codec = codec;

        Preconditions.checkNotNull( uri );
        Preconditions.checkNotNull( service );

        timeoutMetrics = Metrics.counter( "remote_invocation", Tags.of( "service", service, "status", "timeout" ) );
        errorMetrics = Metrics.counter( "remote_invocation", Tags.of( "service", service, "status", "error" ) );
        successMetrics = Metrics.counter( "remote_invocation", Tags.of( "service", service, "status", "success" ) );

        log.debug( "initialize {}", this );
    }

    public static Object proxy( String source, RemoteLocation remote, Class<?> clazz ) {
        String codecName = remote.codec != null ? remote.codec : JavaRemoteCodec.NAME;
        RemoteCodec codec = RemoteCodecs.find( codecName )
            .orElseThrow( () -> new IllegalArgumentException( RemoteCodecs.notFoundMessage( codecName ) ) );

        return Proxy.newProxyInstance( clazz.getClassLoader(), new Class[] { clazz },
            new RemoteInvocationHandler( source, remote.url, remote.name, remote.timeout, codec ) );
    }

    @Override
    public Object invoke( Object proxy, Method method, Object[] args ) throws Throwable {
        if( uri == null ) {
            throw new RemoteInvocationException( "uri == null, source " + source + " -> service " + service + "#" + method.getName() );
        }

        if( method.getDeclaringClass() == Object.class ) {
            return method.invoke( this, args );
        }
        if( method.isDefault() ) {
            return MethodHandles.lookup()
                .unreflectSpecial( method, method.getDeclaringClass() )
                .bindTo( proxy )
                .invokeWithArguments( args );
        }

        Result<?, Throwable> result = invoke( method, args != null ? args : new Object[0] );

        if( CompletableFuture.class.isAssignableFrom( method.getReturnType() ) ) {
            return result.isSuccess()
                ? CompletableFuture.completedFuture( result.successValue )
                : CompletableFuture.failedFuture( result.failureValue );
        }

        if( result.isSuccess() ) {
            return result.successValue;
        } else {
            if( result.failureValue instanceof RuntimeException ) {
                throw result.failureValue;
            } else {
                throw new RuntimeException( result.failureValue );
            }
        }
    }

    private Result<?, Throwable> invoke( Method method, Object[] args ) {
        try {
            byte[] invocationB = getInvocation( method, args );

            InputStreamResponseListener inputStreamResponseListener = new InputStreamResponseListener();

            Request request = OapHttpClient.DEFAULT_HTTP_CLIENT
                .newRequest( uri )
                .method( HttpMethod.POST )
                .body( new BytesRequestContent( codec.contentType(), invocationB ) )
                .timeout( timeout, TimeUnit.MILLISECONDS );

            request.send( inputStreamResponseListener );

            try {
                Response response = inputStreamResponseListener.get( timeout, TimeUnit.MILLISECONDS );
                int status = response.getStatus();
                String contentType = response.getHeaders().get( HttpHeader.CONTENT_TYPE );

                if( status == HTTP_OK && codec != RemoteCodecs.JAVA && !isCodecContentType( contentType ) ) {
                    // a server without this codec (e.g. an old version) answers with its own protocol
                    errorMetrics.increment();
                    inputStreamResponseListener.getInputStream().close();
                    return Result.failure( new RemoteInvocationException( "invocation failed " + this + "#" + service + "@" + method.getName()
                        + ": the server does not support remote codec '" + codec.name() + "'"
                        + " (response Content-Type '" + contentType + "', expected '" + codec.contentType() + "')" ) );
                }

                if( status == HTTP_OK || status == HTTP_NOT_FOUND && isCodecContentType( contentType ) ) {
                    InputStream inputStream = new BufferedInputStream( inputStreamResponseListener.getInputStream() );

                    Result<Object, Throwable> result = codec.readResponse( inputStream, method );
                    if( !result.isSuccess() ) {
                        errorMetrics.increment();
                        return result;
                    }
                    if( result.successValue instanceof Stream<?> stream ) {
                        return Result.success( oap.util.Stream.of( stream ).onClose( successMetrics::increment ) );
                    }
                    successMetrics.increment();
                    return result;
                } else {
                    errorMetrics.increment();
                    RemoteInvocationException ex = new RemoteInvocationException( "invocation failed " + this + "#" + service + "@" + method.getName()
                        + " code " + status
                        + " body '" + new String( inputStreamResponseListener.getInputStream().readAllBytes(), StandardCharsets.UTF_8 ) + "'"
                        + " message '" + response.getReason() + "'" );

                    return Result.failure( ex );
                }
            } catch( InterruptedException | TimeoutException e ) {
                timeoutMetrics.increment();

                return Result.failure( e );
            } catch( ExecutionException e ) {
                errorMetrics.increment();
                return Result.failure( e.getCause() );
            } catch( Throwable e ) {
                errorMetrics.increment();
                return Result.failure( e );
            }

        } catch( Exception e ) {
            errorMetrics.increment();
            return Result.failure( e );
        }
    }

    private boolean isCodecContentType( String contentType ) {
        return RemoteCodecs.mediaType( codec.contentType() ).equals( RemoteCodecs.mediaType( contentType ) );
    }

    private byte[] getInvocation( Method method, Object[] args ) throws IOException {
        Reference reference = ServiceKernelCommand.INSTANCE.reference( service, null );

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        codec.writeRequest( baos, reference.toString(), method, args );

        return baos.toByteArray();
    }

    @Override
    public String toString() {
        return "source:" + source + " -> remote:" + service + "@" + uri;
    }
}
