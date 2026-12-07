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


import lombok.extern.slf4j.Slf4j;
import oap.concurrent.scheduler.Scheduled;
import oap.concurrent.scheduler.Scheduler;
import oap.io.Closeables;
import oap.util.Dates;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Slf4j
public class Mailman implements Runnable, Closeable {
    private final Transport transport;
    private final MailQueue queue;
    private final long retryPeriod;
    private final Semaphore semaphore = new Semaphore( 0 );
    private final Scheduled scheduled;
    /**
     * Max delivery attempts of a message; {@code 0} - unlimited (until {@link MailQueue#brokenMessageTTL}).
     */
    public int maxAttempts = 0;
    /**
     * Backoff cap: the next attempt is in {@code min(retryPeriod * 2^(attempts - 1), maxRetryPeriod)}.
     */
    public long maxRetryPeriod = Dates.h( 1 );
    public List<MailListener> listeners = new ArrayList<>();

    public Mailman( Transport transport, MailQueue queue, long retryPeriod ) {
        super();
        this.transport = transport;
        this.queue = queue;
        this.retryPeriod = retryPeriod;

        scheduled = Scheduler.scheduleWithFixedDelay( retryPeriod, TimeUnit.MILLISECONDS, semaphore::release );
    }

    public void run() {
        var done = false;
        while( !done ) {
            try {
                semaphore.acquire();

                processing();
            } catch( InterruptedException e ) {
                done = true;
            } catch( Exception e ) {
                log.error( e.getMessage(), e );
            }
        }
    }

    /**
     * One pass over the queue.
     */
    public void processing() {
        log.debug( "sending {} messages from queue ...", queue.size() );
        queue.process( this::sendMessage );
    }

    private MailQueue.Decision sendMessage( Message message ) {
        try {
            String response = transport.deliver( message );
            return MailQueue.Decision.remove( () -> fire( message, l -> l.sent( message, response ) ) );
        } catch( Exception e ) {
            message.attempts++;
            boolean permanent = e instanceof MailException me && me.permanent;
            if( permanent
                || maxAttempts > 0 && message.attempts >= maxAttempts
                || queue.isExpired( message ) ) {
                log.error( "message {}: giving up after {} attempt(s) (permanent = {}): {}",
                    message.id, message.attempts, permanent, e.getMessage() );
                return MailQueue.Decision.remove( () -> fire( message, l -> l.failed( message, e ) ) );
            }

            message.nextAttempt = Dates.nowUtc().plus( backoff( message.attempts ) );
            log.warn( "message {}: attempt {} failed, next attempt at {}: {}",
                message.id, message.attempts, message.nextAttempt, e.getMessage() );
            return MailQueue.Decision.update( () -> fire( message, l -> l.retrying( message, e ) ) );
        }
    }

    long backoff( int attempts ) {
        int shift = Math.min( Math.max( attempts - 1, 0 ), 30 );
        long delay = retryPeriod << shift;
        if( delay < 0 || delay >> shift != retryPeriod ) delay = Long.MAX_VALUE;
        return Math.min( delay, maxRetryPeriod );
    }

    private void fire( Message message, Consumer<MailListener> event ) {
        for( MailListener listener : listeners ) {
            try {
                event.accept( listener );
            } catch( Exception e ) {
                log.error( "message {}: listener {} failed", message.id, listener, e );
            }
        }
    }

    public void send( Message message ) {
        log.debug( "enqueue message {}", message.id );

        this.queue.add( message );

        semaphore.release();
    }

    @Override
    public void close() {
        Closeables.close( scheduled );
    }
}
