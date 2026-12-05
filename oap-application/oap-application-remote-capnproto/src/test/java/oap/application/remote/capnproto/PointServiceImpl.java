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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static oap.application.remote.capnproto.TestProto.point;

public class PointServiceImpl implements PointService {
    @Override
    public TestProto.Point.Reader move( TestProto.Point.Reader point, TestProto.Point.Reader delta ) {
        return point( point.getX() + delta.getX(), point.getY() + delta.getY(), point.getLabel() );
    }

    @Override
    public TestProto.Point.Builder toBuilder( TestProto.Point.Builder point ) {
        point.setX( point.getX() * 10 );
        return point;
    }

    @Override
    public TestProto.Point.Reader same( TestProto.Point.Reader point ) {
        return point;
    }

    @Override
    public void fail( TestProto.Point.Reader point ) {
        throw new IllegalStateException( "fail " + point.getLabel() );
    }

    @Override
    public Stream<TestProto.Point.Reader> line( TestProto.Point.Reader count ) {
        return IntStream.range( 0, count.getX() ).mapToObj( i -> point( i, i, "p" + i ) );
    }

    @Override
    public Stream<TestProto.Point.Reader> brokenLine( TestProto.Point.Reader count ) {
        return IntStream.range( 0, count.getX() ).mapToObj( i -> {
            if( i == 1 ) throw new IllegalArgumentException( "broken at " + i );
            return point( i, i, "p" + i );
        } );
    }

    @Override
    public CompletableFuture<TestProto.Point.Reader> async( TestProto.Point.Reader point ) {
        return CompletableFuture.supplyAsync( () -> point( point.getX(), point.getY(), "async" ), CompletableFuture.delayedExecutor( 100, TimeUnit.MILLISECONDS ) );
    }
}
