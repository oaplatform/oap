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
import oap.util.Dates;
import org.joda.time.DateTime;

import java.util.Iterator;
import java.util.function.Predicate;

@Slf4j
public class MailQueue {
    private final MailQueuePersistence mailQueuePersistence;
    public long brokenMessageTTL = Dates.w( 2 );

    public MailQueue( MailQueuePersistence mailQueuePersistence ) {
        this.mailQueuePersistence = mailQueuePersistence;
    }

    public MailQueue() {
        this( null );
    }

    /**
     * Idempotent by {@link Message#id}.
     */
    public void add( Message message ) {
        log.trace( "adding {}", message.id );
        mailQueuePersistence.add( message );
    }

    /**
     * Messages whose {@link Message#nextAttempt} is in the future are skipped.
     * {@code true} - remove; {@code false} - keep unless older than {@link #brokenMessageTTL}.
     */
    public void processing( Predicate<Message> processor ) {
        process( message -> {
            if( processor.test( message ) ) return Decision.REMOVE;
            if( isExpired( message ) ) {
                log.debug( "removing expired message: {}", message.id );
                return Decision.REMOVE;
            }
            return Decision.KEEP;
        } );
    }

    /**
     * Messages whose {@link Message#nextAttempt} is in the future are skipped. For every other message the
     * decision is applied (remove, or update the persisted retry state), then {@link Decision#after} runs.
     */
    public void process( Processor processor ) {
        DateTime now = Dates.nowUtc();
        Iterator<Message> iterator = mailQueuePersistence.iterator();
        while( iterator.hasNext() ) {
            Message message = iterator.next();
            if( message.nextAttempt != null && message.nextAttempt.isAfter( now ) ) continue;

            Decision decision = processor.process( message );
            if( decision.remove() ) iterator.remove();
            else if( decision.update() ) mailQueuePersistence.update( message );

            if( decision.after() != null ) decision.after().run();
        }
    }

    public boolean isExpired( Message message ) {
        return message.created.isBefore( Dates.nowUtc().minus( brokenMessageTTL ) );
    }

    public int size() {
        return mailQueuePersistence.size();
    }

    public Iterable<? extends Message> messages() {
        return mailQueuePersistence;
    }

    @FunctionalInterface
    public interface Processor {
        Decision process( Message message );
    }

    /**
     * @param remove remove the message from the queue
     * @param update persist the changed message (retry state); ignored if {@code remove}
     * @param after  runs after the queue has been changed, nullable
     */
    public record Decision( boolean remove, boolean update, Runnable after ) {
        public static final Decision REMOVE = new Decision( true, false, null );
        public static final Decision KEEP = new Decision( false, false, null );

        public static Decision remove( Runnable after ) {
            return new Decision( true, false, after );
        }

        public static Decision update( Runnable after ) {
            return new Decision( false, true, after );
        }
    }
}
