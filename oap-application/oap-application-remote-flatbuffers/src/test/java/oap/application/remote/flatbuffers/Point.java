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

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * {@code test.fbs}, in the style of flatc --java output.
 */
@SuppressWarnings( { "checkstyle:MethodName", "checkstyle:ParameterName" } )
public final class Point extends Table {
    public static Point getRootAsPoint( ByteBuffer _bb ) {
        _bb.order( ByteOrder.LITTLE_ENDIAN );
        return new Point().__assign( _bb.getInt( _bb.position() ) + _bb.position(), _bb );
    }

    public static Point point( int x, int y, String label ) {
        FlatBufferBuilder builder = new FlatBufferBuilder( 64 );
        int labelOffset = label != null ? builder.createString( label ) : 0;
        builder.finish( createPoint( builder, x, y, labelOffset ) );
        return getRootAsPoint( builder.dataBuffer() );
    }

    public static int createPoint( FlatBufferBuilder builder, int x, int y, int labelOffset ) {
        builder.startTable( 3 );
        builder.addOffset( 2, labelOffset, 0 );
        builder.addInt( 1, y, 0 );
        builder.addInt( 0, x, 0 );
        return builder.endTable();
    }

    public void __init( int _i, ByteBuffer _bb ) {
        __reset( _i, _bb );
    }

    public Point __assign( int _i, ByteBuffer _bb ) {
        __init( _i, _bb );
        return this;
    }

    public int x() {
        int o = __offset( 4 );
        return o != 0 ? bb.getInt( o + bb_pos ) : 0;
    }

    public int y() {
        int o = __offset( 6 );
        return o != 0 ? bb.getInt( o + bb_pos ) : 0;
    }

    public String label() {
        int o = __offset( 8 );
        return o != 0 ? __string( o + bb_pos ) : null;
    }

    @Override
    public String toString() {
        return "Point(" + x() + ", " + y() + ", " + label() + ")";
    }
}
