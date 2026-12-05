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

import com.google.flatbuffers.FlatBufferBuilder;
import com.google.flatbuffers.Table;
import lombok.extern.slf4j.Slf4j;
import oap.application.remote.RemoteCodec;
import oap.application.remote.RemoteErrors;
import oap.application.remote.RemoteInvocationException;
import oap.application.remote.RemoteMethods;
import oap.application.remote.RemoteRequest;
import oap.util.Result;
import oap.util.Stream;

import javax.annotation.Nullable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Language independent protocol, see {@code oap/application/remote/flatbuffers/remote.fbs} and {@code README-remote.md}.
 * Values are flatc generated tables ({@link Table} subclasses with {@code __assign(int, ByteBuffer)}),
 * transferred as complete flatbuffers whose root is the value.
 */
@Slf4j
public final class FlatBuffersRemoteCodec implements RemoteCodec {
    public static final String NAME = "flatbuffers";
    public static final String CONTENT_TYPE = "application/x-oap-remote-flatbuffers";
    public static final int MAX_MESSAGE_SIZE = 64 * 1024 * 1024;

    private static final VarHandle BB_POS = bbPos();

    private static final ClassValue<Optional<MethodHandle>> FACTORIES = new ClassValue<>() {
        @Override
        protected Optional<MethodHandle> computeValue( Class<?> type ) {
            return Optional.ofNullable( lookupFactory( type ) );
        }
    };

    private final RemoteMethods methods = new RemoteMethods( FlatBuffersRemoteCodec::isNative );

    @Nullable
    private static VarHandle bbPos() {
        try {
            return MethodHandles.privateLookupIn( Table.class, MethodHandles.lookup() ).findVarHandle( Table.class, "bb_pos", int.class );
        } catch( ReflectiveOperationException | RuntimeException e ) {
            log.warn( "Table.bb_pos is not accessible, root table check is disabled: {}", e.toString() );
            return null;
        }
    }

    public static boolean isNative( Class<?> type ) {
        return FACTORIES.get( type ).isPresent();
    }

    /**
     * {@code (int, ByteBuffer) -> new T().__assign(int, ByteBuffer)}
     */
    @Nullable
    private static MethodHandle lookupFactory( Class<?> type ) {
        if( !Table.class.isAssignableFrom( type ) || Modifier.isAbstract( type.getModifiers() ) || !Modifier.isPublic( type.getModifiers() ) ) {
            return null;
        }
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodHandle constructor = lookup.findConstructor( type, MethodType.methodType( void.class ) );
            MethodHandle assign = lookup.findVirtual( type, "__assign", MethodType.methodType( type, int.class, ByteBuffer.class ) );
            // (T, int, ByteBuffer) -> (int, ByteBuffer)
            return MethodHandles.foldArguments( assign, constructor ).asType( MethodType.methodType( Object.class, int.class, ByteBuffer.class ) );
        } catch( ReflectiveOperationException e ) {
            return null;
        }
    }

    private static MethodHandle factory( Class<?> type ) {
        return FACTORIES.get( type )
            .orElseThrow( () -> new IllegalArgumentException( "remote codec '" + NAME + "': " + type.getName()
                + " is not a FlatBuffers generated table" ) );
    }

    /**
     * @return the complete flatbuffer whose root table is {@code value}
     */
    static ByteBuffer valueBuffer( Table value ) {
        factory( value.getClass() );
        ByteBuffer bb = value.getByteBuffer().duplicate().order( ByteOrder.LITTLE_ENDIAN );
        int start = bb.position();
        if( BB_POS != null ) {
            int pos = ( int ) BB_POS.get( value );
            if( bb.getInt( start ) + start != pos ) {
                int prefixed = start + 4;
                if( bb.limit() - start >= 8 && bb.getInt( prefixed ) + prefixed == pos ) {
                    start = prefixed;
                } else {
                    throw new IllegalArgumentException( "remote codec '" + NAME + "': " + value.getClass().getName()
                        + " must be the root table of its buffer" );
                }
            }
        }
        return bb.position( start ).slice().order( ByteOrder.LITTLE_ENDIAN );
    }

    /**
     * @param buffer the nested flatbuffer, position 0
     */
    @Nullable
    static Object value( @Nullable ByteBuffer buffer, Class<?> type ) {
        if( buffer == null || type == Void.class ) return null;
        try {
            return factory( type ).invokeExact( buffer.getInt( 0 ), buffer );
        } catch( RuntimeException | Error e ) {
            throw e;
        } catch( Throwable e ) {
            throw new IllegalStateException( e );
        }
    }

    /**
     * @return offset of the {@code [ubyte]} vector or 0 for {@code null}
     */
    static int createValue( FlatBufferBuilder builder, @Nullable Object value ) {
        if( value == null ) return 0;
        if( !( value instanceof Table table ) ) {
            throw new IllegalArgumentException( "remote codec '" + NAME + "': " + value.getClass().getName() + " is not a FlatBuffers generated table" );
        }
        ByteBuffer source = valueBuffer( table );
        ByteBuffer target = builder.createUnintializedVector( 1, source.remaining(), 8 );
        target.put( source );
        return builder.endVector();
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String contentType() {
        return CONTENT_TYPE;
    }

    @Override
    public List<String> validate( Class<?> remoteInterface ) {
        return methods.validate( remoteInterface, NAME );
    }

    @Override
    public void writeRequest( OutputStream output, String service, Method method, Object[] args ) throws IOException {
        FlatBufferBuilder builder = new FlatBufferBuilder( 256 );

        Parameter[] parameters = method.getParameters();
        int[] arguments = new int[parameters.length];
        for( int i = 0; i < parameters.length; i++ ) {
            int value = createValue( builder, args[i] );
            int name = builder.createString( parameters[i].getName() );
            arguments[i] = RemoteFbs.Argument.create( builder, name, value );
        }
        int argumentsVector = RemoteFbs.Request.createArgumentsVector( builder, arguments );
        int serviceOffset = builder.createString( service );
        int methodOffset = builder.createString( method.getName() );
        builder.finishSizePrefixed( RemoteFbs.Request.create( builder, RemoteFbs.VERSION, serviceOffset, methodOffset, argumentsVector ) );

        output.write( builder.sizedByteArray() );
        output.flush();
    }

    @Override
    public Result<Object, Throwable> readResponse( InputStream input, Method method ) throws IOException {
        DataInputStream dis = new DataInputStream( input );
        try {
            Class<?> valueType = RemoteMethods.valueType( method );
            RemoteFbs.Response first = RemoteFbs.Response.getRoot( readMessage( dis ) );

            switch( first.kind() ) {
                case ERROR -> {
                    dis.close();
                    return Result.failure( error( first ) );
                }
                case VALUE -> {
                    Object value = value( first.value(), valueType );
                    dis.close();
                    return Result.success( value );
                }
                case ITEM, END -> {
                    ItemIterator iterator = new ItemIterator( dis, valueType, first );
                    return Result.success( Stream.of( iterator ).onClose( iterator::close ) );
                }
                default -> throw new IOException( "unknown response kind" );
            }
        } catch( IOException | RuntimeException e ) {
            dis.close();
            throw e;
        }
    }

    @Override
    public RemoteRequest readRequest( InputStream input ) throws IOException {
        RemoteFbs.Request request = RemoteFbs.Request.getRoot( readMessage( new DataInputStream( input ) ) );

        if( request.version() != RemoteFbs.VERSION ) {
            throw new IOException( "unsupported protocol version " + request.version() + ", expected " + RemoteFbs.VERSION );
        }
        String service = request.service();
        String method = request.method();
        if( service == null || method == null ) throw new IOException( "service and method are required" );

        return new FlatBuffersRemoteRequest( service, method, request );
    }

    @Override
    public boolean writeResponse( OutputStream output, @Nullable Object value, @Nullable Throwable error ) throws IOException {
        boolean success = error == null;

        if( error != null ) {
            output.write( errorMessage( error ) );
        } else if( value instanceof java.util.stream.Stream<?> stream ) {
            try( stream ) {
                Iterator<?> iterator = stream.iterator();
                while( true ) {
                    byte[] message;
                    try {
                        if( !iterator.hasNext() ) break;
                        message = valueMessage( RemoteFbs.Kind.ITEM, iterator.next() );
                    } catch( RuntimeException e ) {
                        log.warn( "stream failed", e );
                        output.write( errorMessage( e ) );
                        output.flush();
                        return false;
                    }
                    output.write( message );
                }
            }
            output.write( valueMessage( RemoteFbs.Kind.END, null ) );
        } else {
            byte[] message;
            try {
                message = valueMessage( RemoteFbs.Kind.VALUE, value );
            } catch( RuntimeException e ) {
                log.error( "cannot encode result", e );
                message = errorMessage( e );
                success = false;
            }
            output.write( message );
        }
        output.flush();
        return success;
    }

    private static byte[] valueMessage( RemoteFbs.Kind kind, @Nullable Object value ) {
        FlatBufferBuilder builder = new FlatBufferBuilder( 256 );
        int valueOffset = createValue( builder, value );
        builder.finishSizePrefixed( RemoteFbs.Response.create( builder, kind, valueOffset, 0 ) );
        return builder.sizedByteArray();
    }

    private static byte[] errorMessage( Throwable throwable ) {
        FlatBufferBuilder builder = new FlatBufferBuilder( 256 );
        int type = builder.createString( RemoteErrors.type( throwable ) );
        int message = throwable.getMessage() != null ? builder.createString( throwable.getMessage() ) : 0;
        int error = RemoteFbs.Error.create( builder, type, message );
        builder.finishSizePrefixed( RemoteFbs.Response.create( builder, RemoteFbs.Kind.ERROR, 0, error ) );
        return builder.sizedByteArray();
    }

    private static Throwable error( RemoteFbs.Response response ) {
        RemoteFbs.Error error = response.error();
        if( error == null ) return new RemoteInvocationException( "error response without error" );
        return RemoteErrors.recreate( error.type(), error.message() );
    }

    /**
     * @return the buffer of a size-prefixed message, without the prefix
     */
    static ByteBuffer readMessage( DataInputStream input ) throws IOException {
        int size = Integer.reverseBytes( input.readInt() );
        if( size < 0 || size > MAX_MESSAGE_SIZE ) throw new IOException( "invalid message size " + size );
        byte[] bytes = new byte[size];
        input.readFully( bytes );
        return ByteBuffer.wrap( bytes ).order( ByteOrder.LITTLE_ENDIAN );
    }

    private final class FlatBuffersRemoteRequest implements RemoteRequest {
        private final String service;
        private final String method;
        private final RemoteFbs.Request request;

        private FlatBuffersRemoteRequest( String service, String method, RemoteFbs.Request request ) {
            this.service = service;
            this.method = method;
            this.request = request;
        }

        @Override
        public String service() {
            return service;
        }

        @Override
        public String method() {
            return method;
        }

        @Override
        public Method resolve( Class<?> serviceClass ) throws NoSuchMethodException {
            return methods.find( serviceClass, method, request.argumentsLength() );
        }

        @Override
        public Object[] arguments( Method method ) {
            Class<?>[] types = method.getParameterTypes();
            Object[] values = new Object[types.length];
            for( int i = 0; i < types.length; i++ ) {
                values[i] = value( request.arguments( i ).value(), types[i] );
            }
            return values;
        }

        @Override
        public String toString() {
            return NAME + ":" + service + "#" + method + "/" + request.argumentsLength();
        }
    }

    private static final class ItemIterator implements Iterator<Object> {
        private final DataInputStream input;
        private final Class<?> valueType;
        private RemoteFbs.Response next;
        private boolean end;

        private ItemIterator( DataInputStream input, Class<?> valueType, RemoteFbs.Response first ) {
            this.input = input;
            this.valueType = valueType;
            this.next = first;
        }

        @Override
        public boolean hasNext() {
            if( end ) return false;
            try {
                if( next == null ) next = RemoteFbs.Response.getRoot( readMessage( input ) );

                switch( next.kind() ) {
                    case ITEM -> {
                        return true;
                    }
                    case END -> {
                        close();
                        return false;
                    }
                    case ERROR -> {
                        Throwable throwable = error( next );
                        close();
                        if( throwable instanceof RuntimeException re ) throw re;
                        throw new RemoteInvocationException( throwable );
                    }
                    default -> {
                        close();
                        throw new RemoteInvocationException( "unexpected response kind" );
                    }
                }
            } catch( EOFException e ) {
                close();
                throw new UncheckedIOException( "unexpected end of stream", e );
            } catch( IOException e ) {
                close();
                throw new UncheckedIOException( e );
            }
        }

        @Override
        public Object next() {
            if( !hasNext() ) throw new NoSuchElementException();
            Object value = value( Objects.requireNonNull( next ).value(), valueType );
            next = null;
            return value;
        }

        private void close() {
            end = true;
            next = null;
            try {
                input.close();
            } catch( IOException e ) {
                log.trace( "close", e );
            }
        }
    }
}
