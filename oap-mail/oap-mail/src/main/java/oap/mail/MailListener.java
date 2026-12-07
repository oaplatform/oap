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

package oap.mail;

/**
 * Delivery outcome callbacks of {@link Mailman}. Called after the queue has been updated.
 * An exception thrown by a listener is logged and ignored.
 */
public interface MailListener {
    /**
     * The message is delivered and removed from the queue.
     *
     * @param serverResponse the last server response (carries the provider queue id), {@code null} if unknown
     */
    default void sent( Message message, String serverResponse ) {}

    /**
     * A transient failure; the message stays in the queue until {@link Message#nextAttempt}.
     */
    default void retrying( Message message, Exception exception ) {}

    /**
     * A permanent failure, {@code maxAttempts} reached or older than the TTL: the message is removed from the queue.
     */
    default void failed( Message message, Exception exception ) {}
}
