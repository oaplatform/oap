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

import oap.util.Result;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Wire format of the remoting protocol.
 * <p>
 * Implementations are discovered via {@link java.util.ServiceLoader}; the built-in {@code java} codec is always available.
 * The client selects a codec by {@code remote.codec}, the server selects it by the request {@code Content-Type}.
 *
 * @see RemoteCodecs
 */
public interface RemoteCodec {
    /**
     * @return codec name used in {@code remote { codec = ... }}
     */
    String name();

    /**
     * @return media type of the request and response bodies
     */
    String contentType();

    /**
     * @return errors for methods of the remote interface the codec cannot transfer
     */
    default List<String> validate( Class<?> remoteInterface ) {
        return List.of();
    }

    void writeRequest( OutputStream output, String service, Method method, Object[] args ) throws IOException;

    /**
     * Reads the response of {@code method}.
     * A successful {@link java.util.stream.Stream} result is lazy and closes {@code input} when closed or exhausted,
     * otherwise {@code input} is closed before return.
     */
    Result<Object, Throwable> readResponse( InputStream input, Method method ) throws IOException;

    /**
     * @throws IOException malformed request or unsupported protocol version
     */
    RemoteRequest readRequest( InputStream input ) throws IOException;

    /**
     * Writes a value ({@code error == null}), a {@link java.util.stream.Stream} or an error.
     *
     * @return {@code true} if a successful response was written, {@code false} if an error was written
     * (including a failure to encode the value or a failure in the middle of the stream)
     */
    boolean writeResponse( OutputStream output, @Nullable Object value, @Nullable Throwable error ) throws IOException;
}
