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

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import oap.util.Result;
import oap.util.Stream;
import oap.util.function.Try;

import javax.annotation.Nullable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

import static oap.http.Http.ContentType.APPLICATION_OCTET_STREAM;

/**
 * Java-only protocol v{@value RemoteInvocation#VERSION}: Java serialization of {@link RemoteInvocation} and of the values.
 * <pre>
 * request:  int32 version, int32 size, RemoteInvocation
 * response: bool success
 *           success: bool stream
 *                    stream:  (bool true, int32 size, value)* bool false
 *                    !stream: int32 size, value
 *           failure: int32 size, Throwable
 * </pre>
 */
@Slf4j
public final class JavaRemoteCodec implements RemoteCodec {
    public static final String NAME = "java";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String contentType() {
        return APPLICATION_OCTET_STREAM;
    }

    @Override
    public void writeRequest( OutputStream output, String service, Method method, Object[] args ) throws IOException {
        Parameter[] parameters = method.getParameters();
        List<RemoteInvocation.Argument> arguments = new ArrayList<>( parameters.length );
        for( int i = 0; i < parameters.length; i++ ) {
            arguments.add( new RemoteInvocation.Argument( parameters[i].getName(), parameters[i].getType(), args[i] ) );
        }

        DataOutputStream out = new DataOutputStream( output );
        out.writeInt( RemoteInvocation.VERSION );
        RemoteObjectCodec.writeObjectWithSize( out, new RemoteInvocation( service, method.getName(), arguments ) );
        out.flush();
    }

    @Override
    public Result<Object, Throwable> readResponse( InputStream input, Method method ) throws IOException {
        DataInputStream dis = new DataInputStream( input );
        try {
            if( !dis.readBoolean() ) {
                Throwable throwable = RemoteObjectCodec.readObjectWithSize( dis );
                dis.close();
                return Result.failure( throwable );
            }
            if( dis.readBoolean() ) {
                return Result.success( Stream.of( new ChainIterator( dis ) ).onClose( Try.run( dis::close ) ) );
            }
            Object value = RemoteObjectCodec.readObjectWithSize( dis );
            dis.close();
            return Result.success( value );
        } catch( IOException | RuntimeException e ) {
            dis.close();
            throw e;
        }
    }

    @Override
    public RemoteRequest readRequest( InputStream input ) throws IOException {
        return new JavaRemoteRequest( readInvocation( input ) );
    }

    public RemoteInvocation readInvocation( InputStream input ) throws IOException {
        DataInputStream dis = new DataInputStream( input );
        int version = dis.readInt();
        if( version != RemoteInvocation.VERSION ) throw new IOException( "Unsupported RPC protocol version: " + version );

        RemoteInvocation invocation = RemoteObjectCodec.readObjectWithSize( dis );
        log.trace( "invoke v{} - {}", version, invocation );
        return invocation;
    }

    @Override
    public boolean writeResponse( OutputStream output, @Nullable Object value, @Nullable Throwable error ) throws IOException {
        DataOutputStream dos = new DataOutputStream( output );
        dos.writeBoolean( error == null );

        if( error != null ) {
            RemoteObjectCodec.writeObjectWithSize( dos, error );
        } else if( value instanceof java.util.stream.Stream<?> stream ) {
            dos.writeBoolean( true );

            try( stream ) {
                stream.forEach( Try.consume( obj -> {
                    dos.writeBoolean( true );
                    RemoteObjectCodec.writeObjectWithSize( dos, obj );
                } ) );
            }
            dos.writeBoolean( false );
        } else {
            dos.writeBoolean( false );
            RemoteObjectCodec.writeObjectWithSize( dos, value );
        }
        dos.flush();
        // encoding failures are thrown: the protocol has no way to report them after the header
        return error == null;
    }

    private record JavaRemoteRequest( RemoteInvocation invocation ) implements RemoteRequest {
        @Override
        public String service() {
            return invocation.service;
        }

        @Override
        public String method() {
            return invocation.method;
        }

        @Override
        public Method resolve( Class<?> serviceClass ) throws NoSuchMethodException {
            return serviceClass.getMethod( invocation.method, invocation.types() );
        }

        @Override
        public Object[] arguments( Method method ) {
            return invocation.values();
        }

        @Override
        public String toString() {
            return invocation.toString();
        }
    }

    private static final class ChainIterator implements Iterator<Object> {
        private final DataInputStream dis;
        private Object obj;
        private boolean end;

        ChainIterator( DataInputStream dis ) {
            this.dis = dis;
        }

        @SneakyThrows
        @Override
        public boolean hasNext() {
            if( end ) return false;
            if( obj != null ) return true;

            if( dis.readBoolean() ) {
                obj = RemoteObjectCodec.readObjectWithSize( dis );
            } else {
                end = true;
                obj = null;
                dis.close();
            }

            return obj != null;
        }

        @Override
        public Object next() {
            if( !hasNext() ) throw new NoSuchElementException();
            Object o = obj;
            obj = null;
            return o;
        }
    }
}
