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

package oap.application.remote.capnproto;

import lombok.extern.slf4j.Slf4j;
import oap.application.remote.RemoteCodec;
import oap.application.remote.RemoteErrors;
import oap.application.remote.RemoteInvocationException;
import oap.application.remote.RemoteMethods;
import oap.application.remote.RemoteRequest;
import oap.util.Result;
import oap.util.Stream;
import org.capnproto.AnyPointer;
import org.capnproto.MessageBuilder;
import org.capnproto.MessageReader;
import org.capnproto.Serialize;
import org.capnproto.StructBuilder;
import org.capnproto.StructFactory;
import org.capnproto.StructList;
import org.capnproto.StructReader;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Language independent protocol, see {@code oap/application/remote/capnproto/remote.capnp} and {@code README-remote.md}.
 * Values are capnpc-java generated structs: {@code Foo.Reader} or {@code Foo.Builder}.
 */
@Slf4j
public final class CapnProtoRemoteCodec implements RemoteCodec {
    public static final String NAME = "capnproto";
    public static final String CONTENT_TYPE = "application/x-oap-remote-capnproto";

    private static final ClassValue<Optional<StructFactory<?, ?>>> FACTORIES = new ClassValue<>() {
        @Override
        protected Optional<StructFactory<?, ?>> computeValue( Class<?> type ) {
            return Optional.ofNullable( lookupFactory( type ) );
        }
    };

    private final RemoteMethods methods = new RemoteMethods( CapnProtoRemoteCodec::isNative );

    public static boolean isNative( Class<?> type ) {
        return FACTORIES.get( type ).isPresent();
    }

    /**
     * {@code Foo.Reader}/{@code Foo.Builder} with {@code public static final Foo.Factory factory} in {@code Foo}.
     */
    @Nullable
    private static StructFactory<?, ?> lookupFactory( Class<?> type ) {
        if( !StructReader.class.isAssignableFrom( type ) && !StructBuilder.class.isAssignableFrom( type ) ) return null;
        Class<?> enclosing = type.getEnclosingClass();
        if( enclosing == null ) return null;
        try {
            Field field = enclosing.getField( "factory" );
            if( !Modifier.isStatic( field.getModifiers() ) || !StructFactory.class.isAssignableFrom( field.getType() ) ) return null;
            return ( StructFactory<?, ?> ) field.get( null );
        } catch( NoSuchFieldException | IllegalAccessException e ) {
            return null;
        }
    }

    @SuppressWarnings( "unchecked" )
    private static StructFactory<Object, StructReader> factory( Class<?> type ) {
        return ( StructFactory<Object, StructReader> ) FACTORIES.get( type )
            .orElseThrow( () -> new IllegalArgumentException( "remote codec '" + NAME + "': " + type.getName()
                + " is not a Cap'n Proto generated struct Reader/Builder" ) );
    }

    static void setValue( AnyPointer.Builder pointer, @Nullable Object value ) {
        if( value == null ) return;
        StructFactory<Object, StructReader> factory = factory( value.getClass() );
        StructReader reader = value instanceof StructBuilder ? factory.asReader( value ) : ( StructReader ) value;
        pointer.setAs( factory, reader );
    }

    @Nullable
    static Object getValue( AnyPointer.Reader pointer, Class<?> type ) {
        if( type == Void.class || pointer.isNull() ) return null;
        StructFactory<Object, StructReader> factory = factory( type );
        StructReader reader = pointer.getAs( factory );
        if( StructBuilder.class.isAssignableFrom( type ) ) {
            MessageBuilder message = new MessageBuilder();
            message.setRoot( factory, reader );
            return message.getRoot( factory );
        }
        return reader;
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
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Request.Builder request = message.initRoot( RemoteProto.Request.factory );
        request.setVersion( RemoteProto.VERSION );
        request.setService( service );
        request.setMethod( method.getName() );

        Parameter[] parameters = method.getParameters();
        StructList.Builder<RemoteProto.Argument.Builder> arguments = request.initArguments( parameters.length );
        for( int i = 0; i < parameters.length; i++ ) {
            RemoteProto.Argument.Builder argument = arguments.get( i );
            argument.setName( parameters[i].getName() );
            setValue( argument.getValue(), args[i] );
        }

        write( output, message );
    }

    @Override
    public Result<Object, Throwable> readResponse( InputStream input, Method method ) throws IOException {
        ReadableByteChannel channel = Channels.newChannel( input );
        try {
            Class<?> valueType = RemoteMethods.valueType( method );
            RemoteProto.Response.Reader first = readMessage( channel );

            switch( first.getKind() ) {
                case ERROR -> {
                    channel.close();
                    return Result.failure( error( first ) );
                }
                case VALUE -> {
                    Object value = getValue( first.getValue(), valueType );
                    channel.close();
                    return Result.success( value );
                }
                case ITEM, END -> {
                    ItemIterator iterator = new ItemIterator( channel, valueType, first );
                    return Result.success( Stream.of( iterator ).onClose( iterator::close ) );
                }
                default -> throw new IOException( "unknown response kind" );
            }
        } catch( IOException | RuntimeException e ) {
            channel.close();
            throw e;
        }
    }

    @Override
    public RemoteRequest readRequest( InputStream input ) throws IOException {
        MessageReader message = Serialize.read( Channels.newChannel( input ) );
        RemoteProto.Request.Reader request = message.getRoot( RemoteProto.Request.factory );

        if( request.getVersion() != RemoteProto.VERSION ) {
            throw new IOException( "unsupported protocol version " + request.getVersion() + ", expected " + RemoteProto.VERSION );
        }
        String service = request.getService();
        String method = request.getMethod();
        if( service == null || method == null ) throw new IOException( "service and method are required" );

        return new CapnProtoRemoteRequest( service, method, request.getArguments() );
    }

    @Override
    public boolean writeResponse( OutputStream output, @Nullable Object value, @Nullable Throwable error ) throws IOException {
        WritableByteChannel channel = Channels.newChannel( output );
        boolean success = error == null;

        if( error != null ) {
            Serialize.write( channel, errorMessage( error ) );
        } else if( value instanceof java.util.stream.Stream<?> stream ) {
            try( stream ) {
                Iterator<?> iterator = stream.iterator();
                while( true ) {
                    MessageBuilder message;
                    try {
                        if( !iterator.hasNext() ) break;
                        message = valueMessage( RemoteProto.Kind.ITEM, iterator.next() );
                    } catch( RuntimeException e ) {
                        log.warn( "stream failed", e );
                        Serialize.write( channel, errorMessage( e ) );
                        output.flush();
                        return false;
                    }
                    Serialize.write( channel, message );
                }
            }
            MessageBuilder end = new MessageBuilder();
            end.initRoot( RemoteProto.Response.factory ).setKind( RemoteProto.Kind.END );
            Serialize.write( channel, end );
        } else {
            MessageBuilder message;
            try {
                message = valueMessage( RemoteProto.Kind.VALUE, value );
            } catch( RuntimeException e ) {
                log.error( "cannot encode result", e );
                message = errorMessage( e );
                success = false;
            }
            Serialize.write( channel, message );
        }
        output.flush();
        return success;
    }

    private static MessageBuilder valueMessage( RemoteProto.Kind kind, @Nullable Object value ) {
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Response.Builder response = message.initRoot( RemoteProto.Response.factory );
        response.setKind( kind );
        setValue( response.getValue(), value );
        return message;
    }

    private static MessageBuilder errorMessage( Throwable throwable ) {
        MessageBuilder message = new MessageBuilder();
        RemoteProto.Response.Builder response = message.initRoot( RemoteProto.Response.factory );
        response.setKind( RemoteProto.Kind.ERROR );
        RemoteProto.Error.Builder error = response.initError();
        error.setType( RemoteErrors.type( throwable ) );
        if( throwable.getMessage() != null ) error.setMessage( throwable.getMessage() );
        return message;
    }

    private static Throwable error( RemoteProto.Response.Reader response ) {
        if( !response.hasError() ) return new RemoteInvocationException( "error response without error" );
        RemoteProto.Error.Reader error = response.getError();
        return RemoteErrors.recreate( error.getType(), error.getMessage() );
    }

    private static RemoteProto.Response.Reader readMessage( ReadableByteChannel channel ) throws IOException {
        return Serialize.read( channel ).getRoot( RemoteProto.Response.factory );
    }

    private static void write( OutputStream output, MessageBuilder message ) throws IOException {
        Serialize.write( Channels.newChannel( output ), message );
        output.flush();
    }

    private final class CapnProtoRemoteRequest implements RemoteRequest {
        private final String service;
        private final String method;
        private final StructList.Reader<RemoteProto.Argument.Reader> arguments;

        private CapnProtoRemoteRequest( String service, String method, StructList.Reader<RemoteProto.Argument.Reader> arguments ) {
            this.service = service;
            this.method = method;
            this.arguments = arguments;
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
            return methods.find( serviceClass, method, arguments.size() );
        }

        @Override
        public Object[] arguments( Method method ) {
            Class<?>[] types = method.getParameterTypes();
            Object[] values = new Object[types.length];
            for( int i = 0; i < types.length; i++ ) {
                values[i] = getValue( arguments.get( i ).getValue(), types[i] );
            }
            return values;
        }

        @Override
        public String toString() {
            return NAME + ":" + service + "#" + method + "/" + arguments.size();
        }
    }

    private static final class ItemIterator implements Iterator<Object> {
        private final ReadableByteChannel channel;
        private final Class<?> valueType;
        private RemoteProto.Response.Reader next;
        private boolean end;

        private ItemIterator( ReadableByteChannel channel, Class<?> valueType, RemoteProto.Response.Reader first ) {
            this.channel = channel;
            this.valueType = valueType;
            this.next = first;
        }

        @Override
        public boolean hasNext() {
            if( end ) return false;
            try {
                if( next == null ) next = readMessage( channel );

                switch( next.getKind() ) {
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
                        RemoteProto.Kind kind = next.getKind();
                        close();
                        throw new RemoteInvocationException( "unexpected response kind " + kind );
                    }
                }
            } catch( IOException e ) {
                close();
                throw new UncheckedIOException( e );
            }
        }

        @Override
        public Object next() {
            if( !hasNext() ) throw new NoSuchElementException();
            Object value = getValue( Objects.requireNonNull( next ).getValue(), valueType );
            next = null;
            return value;
        }

        private void close() {
            end = true;
            next = null;
            try {
                channel.close();
            } catch( IOException e ) {
                log.trace( "close", e );
            }
        }
    }
}
