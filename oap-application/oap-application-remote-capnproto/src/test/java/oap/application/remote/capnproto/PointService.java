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
import java.util.stream.Stream;

public interface PointService {
    TestProto.Point.Reader move( TestProto.Point.Reader point, TestProto.Point.Reader delta );

    TestProto.Point.Builder toBuilder( TestProto.Point.Builder point );

    TestProto.Point.Reader same( TestProto.Point.Reader point );

    void fail( TestProto.Point.Reader point );

    Stream<TestProto.Point.Reader> line( TestProto.Point.Reader count );

    Stream<TestProto.Point.Reader> brokenLine( TestProto.Point.Reader count );

    CompletableFuture<TestProto.Point.Reader> async( TestProto.Point.Reader point );
}
