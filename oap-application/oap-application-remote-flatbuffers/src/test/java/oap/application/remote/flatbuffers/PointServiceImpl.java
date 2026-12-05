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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static oap.application.remote.flatbuffers.Point.point;

public class PointServiceImpl implements PointService {
    @Override
    public Point move( Point point, Point delta ) {
        return point( point.x() + delta.x(), point.y() + delta.y(), point.label() );
    }

    @Override
    public Point same( Point point ) {
        return point;
    }

    @Override
    public void fail( Point point ) {
        throw new IllegalStateException( "fail " + point.label() );
    }

    @Override
    public Stream<Point> line( Point count ) {
        return IntStream.range( 0, count.x() ).mapToObj( i -> point( i, i, "p" + i ) );
    }

    @Override
    public Stream<Point> brokenLine( Point count ) {
        return IntStream.range( 0, count.x() ).mapToObj( i -> {
            if( i == 1 ) throw new IllegalArgumentException( "broken at " + i );
            return point( i, i, "p" + i );
        } );
    }

    @Override
    public CompletableFuture<Point> async( Point point ) {
        return CompletableFuture.supplyAsync( () -> point( point.x(), point.y(), "async" ), CompletableFuture.delayedExecutor( 100, TimeUnit.MILLISECONDS ) );
    }
}
