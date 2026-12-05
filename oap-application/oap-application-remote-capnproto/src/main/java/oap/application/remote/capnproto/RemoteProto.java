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

import org.capnproto.AnyPointer;
import org.capnproto.SegmentBuilder;
import org.capnproto.SegmentReader;
import org.capnproto.StructBuilder;
import org.capnproto.StructFactory;
import org.capnproto.StructList;
import org.capnproto.StructReader;
import org.capnproto.StructSize;
import org.capnproto.Text;

import javax.annotation.Nullable;

/**
 * Envelope of the Cap'n Proto protocol, layout of {@code oap/application/remote/capnproto/remote.capnp}.
 * <p>
 * Written by hand in the style of capnpc-java output (the schema compiler is not part of the build).
 * Field offsets must follow the schema layout, see {@code RemoteProtoGoldenTest}.
 */
@SuppressWarnings( { "checkstyle:TypeName", "checkstyle:ConstantName", "checkstyle:MethodName" } )
public final class RemoteProto {
    public static final int VERSION = 1;

    private RemoteProto() {
    }

    @Nullable
    private static String text( @Nullable Text.Reader reader ) {
        return reader != null ? reader.toString() : null;
    }

    public enum Kind {
        VALUE,
        ITEM,
        END,
        ERROR,
        _NOT_IN_SCHEMA;

        private static final Kind[] VALUES = values();

        static Kind of( short value ) {
            return value >= 0 && value < VALUES.length - 1 ? VALUES[value] : _NOT_IN_SCHEMA;
        }
    }

    /**
     * {@code struct Request { version @0 :UInt16; service @1 :Text; method @2 :Text; arguments @3 :List(Argument); }}
     */
    public static final class Request {
        public static final StructSize STRUCT_SIZE = new StructSize( ( short ) 1, ( short ) 3 );
        public static final Factory factory = new Factory();

        private Request() {
        }

        public static final class Factory extends StructFactory<Builder, Reader> {
            @Override
            public Reader constructReader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                return new Reader( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            @Override
            public Builder constructBuilder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                return new Builder( segment, data, pointers, dataSize, pointerCount );
            }

            @Override
            public StructSize structSize() {
                return STRUCT_SIZE;
            }

            @Override
            public Reader asReader( Builder builder ) {
                return builder.asReader();
            }
        }

        public static final class Builder extends StructBuilder {
            Builder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                super( segment, data, pointers, dataSize, pointerCount );
            }

            public Reader asReader() {
                return new Reader( segment, data, pointers, dataSize, pointerCount, 0x7fffffff );
            }

            public int getVersion() {
                return _getShortField( 0 ) & 0xFFFF;
            }

            public void setVersion( int value ) {
                _setShortField( 0, ( short ) value );
            }

            public void setService( String value ) {
                _setPointerField( Text.factory, 0, new Text.Reader( value ) );
            }

            public void setMethod( String value ) {
                _setPointerField( Text.factory, 1, new Text.Reader( value ) );
            }

            public StructList.Builder<Argument.Builder> initArguments( int size ) {
                return _initPointerField( Argument.listFactory, 2, size );
            }
        }

        public static final class Reader extends StructReader {
            Reader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                super( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            public int getVersion() {
                return _getShortField( 0 ) & 0xFFFF;
            }

            @Nullable
            public String getService() {
                return _pointerFieldIsNull( 0 ) ? null : text( _getPointerField( Text.factory, 0, null, 0, 0 ) );
            }

            @Nullable
            public String getMethod() {
                return _pointerFieldIsNull( 1 ) ? null : text( _getPointerField( Text.factory, 1, null, 0, 0 ) );
            }

            public StructList.Reader<Argument.Reader> getArguments() {
                return _getPointerField( Argument.listFactory, 2, null, 0 );
            }
        }
    }

    /**
     * {@code struct Argument { name @0 :Text; value @1 :AnyPointer; }}
     */
    public static final class Argument {
        public static final StructSize STRUCT_SIZE = new StructSize( ( short ) 0, ( short ) 2 );
        public static final Factory factory = new Factory();
        public static final StructList.Factory<Builder, Reader> listFactory = new StructList.Factory<>( factory );

        private Argument() {
        }

        public static final class Factory extends StructFactory<Builder, Reader> {
            @Override
            public Reader constructReader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                return new Reader( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            @Override
            public Builder constructBuilder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                return new Builder( segment, data, pointers, dataSize, pointerCount );
            }

            @Override
            public StructSize structSize() {
                return STRUCT_SIZE;
            }

            @Override
            public Reader asReader( Builder builder ) {
                return builder.asReader();
            }
        }

        public static final class Builder extends StructBuilder {
            Builder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                super( segment, data, pointers, dataSize, pointerCount );
            }

            public Reader asReader() {
                return new Reader( segment, data, pointers, dataSize, pointerCount, 0x7fffffff );
            }

            public void setName( String value ) {
                _setPointerField( Text.factory, 0, new Text.Reader( value ) );
            }

            public AnyPointer.Builder getValue() {
                return _getPointerField( AnyPointer.factory, 1 );
            }
        }

        public static final class Reader extends StructReader {
            Reader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                super( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            @Nullable
            public String getName() {
                return _pointerFieldIsNull( 0 ) ? null : text( _getPointerField( Text.factory, 0, null, 0, 0 ) );
            }

            public AnyPointer.Reader getValue() {
                return _getPointerField( AnyPointer.factory, 1 );
            }
        }
    }

    /**
     * {@code struct Response { kind @0 :Kind; value @1 :AnyPointer; error @2 :Error; }}
     */
    public static final class Response {
        public static final StructSize STRUCT_SIZE = new StructSize( ( short ) 1, ( short ) 2 );
        public static final Factory factory = new Factory();

        private Response() {
        }

        public static final class Factory extends StructFactory<Builder, Reader> {
            @Override
            public Reader constructReader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                return new Reader( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            @Override
            public Builder constructBuilder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                return new Builder( segment, data, pointers, dataSize, pointerCount );
            }

            @Override
            public StructSize structSize() {
                return STRUCT_SIZE;
            }

            @Override
            public Reader asReader( Builder builder ) {
                return builder.asReader();
            }
        }

        public static final class Builder extends StructBuilder {
            Builder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                super( segment, data, pointers, dataSize, pointerCount );
            }

            public Reader asReader() {
                return new Reader( segment, data, pointers, dataSize, pointerCount, 0x7fffffff );
            }

            public Kind getKind() {
                return Kind.of( _getShortField( 0 ) );
            }

            public void setKind( Kind value ) {
                if( value == Kind._NOT_IN_SCHEMA ) throw new IllegalArgumentException( "kind " + value );
                _setShortField( 0, ( short ) value.ordinal() );
            }

            public AnyPointer.Builder getValue() {
                return _getPointerField( AnyPointer.factory, 0 );
            }

            public Error.Builder initError() {
                return _initPointerField( Error.factory, 1, 0 );
            }
        }

        public static final class Reader extends StructReader {
            Reader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                super( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            public Kind getKind() {
                return Kind.of( _getShortField( 0 ) );
            }

            public AnyPointer.Reader getValue() {
                return _getPointerField( AnyPointer.factory, 0 );
            }

            public boolean hasError() {
                return !_pointerFieldIsNull( 1 );
            }

            public Error.Reader getError() {
                return _getPointerField( Error.factory, 1, null, 0 );
            }
        }
    }

    /**
     * {@code struct Error { type @0 :Text; message @1 :Text; }}
     */
    public static final class Error {
        public static final StructSize STRUCT_SIZE = new StructSize( ( short ) 0, ( short ) 2 );
        public static final Factory factory = new Factory();

        private Error() {
        }

        public static final class Factory extends StructFactory<Builder, Reader> {
            @Override
            public Reader constructReader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                return new Reader( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            @Override
            public Builder constructBuilder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                return new Builder( segment, data, pointers, dataSize, pointerCount );
            }

            @Override
            public StructSize structSize() {
                return STRUCT_SIZE;
            }

            @Override
            public Reader asReader( Builder builder ) {
                return builder.asReader();
            }
        }

        public static final class Builder extends StructBuilder {
            Builder( SegmentBuilder segment, int data, int pointers, int dataSize, short pointerCount ) {
                super( segment, data, pointers, dataSize, pointerCount );
            }

            public Reader asReader() {
                return new Reader( segment, data, pointers, dataSize, pointerCount, 0x7fffffff );
            }

            public void setType( String value ) {
                _setPointerField( Text.factory, 0, new Text.Reader( value ) );
            }

            public void setMessage( String value ) {
                _setPointerField( Text.factory, 1, new Text.Reader( value ) );
            }
        }

        public static final class Reader extends StructReader {
            Reader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                super( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            @Nullable
            public String getType() {
                return _pointerFieldIsNull( 0 ) ? null : text( _getPointerField( Text.factory, 0, null, 0, 0 ) );
            }

            @Nullable
            public String getMessage() {
                return _pointerFieldIsNull( 1 ) ? null : text( _getPointerField( Text.factory, 1, null, 0, 0 ) );
            }
        }
    }
}
