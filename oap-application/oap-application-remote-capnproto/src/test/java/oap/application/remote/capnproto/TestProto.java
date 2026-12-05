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

import org.capnproto.MessageBuilder;
import org.capnproto.SegmentBuilder;
import org.capnproto.SegmentReader;
import org.capnproto.StructBuilder;
import org.capnproto.StructFactory;
import org.capnproto.StructReader;
import org.capnproto.StructSize;
import org.capnproto.Text;

/**
 * {@code test.capnp}, in the style of capnpc-java output.
 */
@SuppressWarnings( { "checkstyle:ConstantName" } )
public final class TestProto {
    private TestProto() {
    }

    public static Point.Reader point( int x, int y, String label ) {
        return builder( x, y, label ).asReader();
    }

    public static Point.Builder builder( int x, int y, String label ) {
        Point.Builder builder = new MessageBuilder().initRoot( Point.factory );
        builder.setX( x );
        builder.setY( y );
        if( label != null ) builder.setLabel( label );
        return builder;
    }

    public static final class Point {
        public static final StructSize STRUCT_SIZE = new StructSize( ( short ) 1, ( short ) 1 );
        public static final Factory factory = new Factory();

        private Point() {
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

            public int getX() {
                return _getIntField( 0 );
            }

            public void setX( int value ) {
                _setIntField( 0, value );
            }

            public int getY() {
                return _getIntField( 1 );
            }

            public void setY( int value ) {
                _setIntField( 1, value );
            }

            public void setLabel( String value ) {
                _setPointerField( Text.factory, 0, new Text.Reader( value ) );
            }
        }

        public static final class Reader extends StructReader {
            Reader( SegmentReader segment, int data, int pointers, int dataSize, short pointerCount, int nestingLimit ) {
                super( segment, data, pointers, dataSize, pointerCount, nestingLimit );
            }

            public int getX() {
                return _getIntField( 0 );
            }

            public int getY() {
                return _getIntField( 1 );
            }

            public String getLabel() {
                return _pointerFieldIsNull( 0 ) ? null : _getPointerField( Text.factory, 0, null, 0, 0 ).toString();
            }

            @Override
            public String toString() {
                return "Point(" + getX() + ", " + getY() + ", " + getLabel() + ")";
            }
        }
    }
}
