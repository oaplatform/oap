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

import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Envelope of the FlatBuffers protocol, tables of {@code oap/application/remote/flatbuffers/remote.fbs}.
 * <p>
 * Written by hand in the style of flatc output (the schema compiler is not part of the build).
 * Field ids must follow the schema, see {@code RemoteFbsGoldenTest}.
 */
public final class RemoteFbs {
    public static final int VERSION = 1;

    private RemoteFbs() {
    }

    private static int vtable( int id ) {
        return 4 + 2 * id;
    }

    public enum Kind {
        VALUE, ITEM, END, ERROR, UNKNOWN;

        private static final Kind[] VALUES = values();

        static Kind of( int value ) {
            return value >= 0 && value < VALUES.length - 1 ? VALUES[value] : UNKNOWN;
        }
    }

    /**
     * {@code table Request { version: ushort; service: string; method: string; arguments: [Argument]; }}
     */
    public static final class Request extends Table {
        public static Request getRoot( ByteBuffer bb ) {
            bb.order( ByteOrder.LITTLE_ENDIAN );
            Request request = new Request();
            request.__reset( bb.getInt( bb.position() ) + bb.position(), bb );
            return request;
        }

        public static int create( FlatBufferBuilder builder, int version, int service, int method, int arguments ) {
            builder.startTable( 4 );
            builder.addOffset( 3, arguments, 0 );
            builder.addOffset( 2, method, 0 );
            builder.addOffset( 1, service, 0 );
            builder.addShort( 0, ( short ) version, 0 );
            return builder.endTable();
        }

        public static int createArgumentsVector( FlatBufferBuilder builder, int[] arguments ) {
            builder.startVector( 4, arguments.length, 4 );
            for( int i = arguments.length - 1; i >= 0; i-- ) builder.addOffset( arguments[i] );
            return builder.endVector();
        }

        public int version() {
            int o = __offset( vtable( 0 ) );
            return o != 0 ? bb.getShort( o + bb_pos ) & 0xFFFF : 0;
        }

        @Nullable
        public String service() {
            int o = __offset( vtable( 1 ) );
            return o != 0 ? __string( o + bb_pos ) : null;
        }

        @Nullable
        public String method() {
            int o = __offset( vtable( 2 ) );
            return o != 0 ? __string( o + bb_pos ) : null;
        }

        public int argumentsLength() {
            int o = __offset( vtable( 3 ) );
            return o != 0 ? __vector_len( o ) : 0;
        }

        public Argument arguments( int j ) {
            int o = __offset( vtable( 3 ) );
            if( o == 0 ) throw new IndexOutOfBoundsException( j );
            return new Argument().assign( __indirect( __vector( o ) + j * 4 ), bb );
        }
    }

    /**
     * {@code table Argument { name: string; value: [ubyte]; }}
     */
    public static final class Argument extends AbstractBytesTable {
        Argument assign( int i, ByteBuffer buffer ) {
            __reset( i, buffer );
            return this;
        }

        public static int create( FlatBufferBuilder builder, int name, int value ) {
            builder.startTable( 2 );
            builder.addOffset( 1, value, 0 );
            builder.addOffset( 0, name, 0 );
            return builder.endTable();
        }

        @Nullable
        public String name() {
            int o = __offset( vtable( 0 ) );
            return o != 0 ? __string( o + bb_pos ) : null;
        }

        /**
         * @return the nested flatbuffer (position 0, little endian) or {@code null}
         */
        @Nullable
        public ByteBuffer value() {
            return bytes( vtable( 1 ) );
        }
    }

    /**
     * {@code table Response { kind: Kind; value: [ubyte]; error: Error; }}
     */
    public static final class Response extends AbstractBytesTable {
        public static Response getRoot( ByteBuffer bb ) {
            bb.order( ByteOrder.LITTLE_ENDIAN );
            Response response = new Response();
            response.__reset( bb.getInt( bb.position() ) + bb.position(), bb );
            return response;
        }

        public static int create( FlatBufferBuilder builder, Kind kind, int value, int error ) {
            builder.startTable( 3 );
            builder.addOffset( 2, error, 0 );
            builder.addOffset( 1, value, 0 );
            builder.addShort( 0, ( short ) kind.ordinal(), 0 );
            return builder.endTable();
        }

        public Kind kind() {
            int o = __offset( vtable( 0 ) );
            return Kind.of( o != 0 ? bb.getShort( o + bb_pos ) & 0xFFFF : 0 );
        }

        @Nullable
        public ByteBuffer value() {
            return bytes( vtable( 1 ) );
        }

        @Nullable
        public Error error() {
            int o = __offset( vtable( 2 ) );
            if( o == 0 ) return null;
            return new Error().assign( __indirect( o + bb_pos ), bb );
        }
    }

    /**
     * {@code table Error { type: string; message: string; }}
     */
    public static final class Error extends Table {
        Error assign( int i, ByteBuffer buffer ) {
            __reset( i, buffer );
            return this;
        }

        public static int create( FlatBufferBuilder builder, int type, int message ) {
            builder.startTable( 2 );
            builder.addOffset( 1, message, 0 );
            builder.addOffset( 0, type, 0 );
            return builder.endTable();
        }

        @Nullable
        public String type() {
            int o = __offset( vtable( 0 ) );
            return o != 0 ? __string( o + bb_pos ) : null;
        }

        @Nullable
        public String message() {
            int o = __offset( vtable( 1 ) );
            return o != 0 ? __string( o + bb_pos ) : null;
        }
    }

    /**
     * Table with {@code [ubyte]} fields holding nested flatbuffers.
     */
    abstract static class AbstractBytesTable extends Table {
        /**
         * @return the vector content as a buffer (position 0, little endian) or {@code null} if the field is absent
         */
        @Nullable
        protected ByteBuffer bytes( int vtableOffset ) {
            int o = __offset( vtableOffset );
            if( o == 0 ) return null;
            int start = __vector( o );
            int length = __vector_len( o );
            return bb.duplicate().position( start ).limit( start + length ).slice().order( ByteOrder.LITTLE_ENDIAN );
        }
    }
}
